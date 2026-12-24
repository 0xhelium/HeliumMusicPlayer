package com.helium.musicplayer.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.Track
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class MonthlyReportData(
    val totalPlays: Int = 0,
    val totalHours: Float = 0f,
    val uniqueArtists: Int = 0,
    val streakDays: Int = 0,
    val peakInsight: String = "",
    val topArtists: List<Pair<String, Int>> = emptyList(),
    val topTracks: List<Pair<String, Int>> = emptyList(),
    val personaTag: String? = null,
    val aiSummary: String? = null
)

object ShareCardGenerator {

    fun renderLyricPosterBitmap(
        title: String,
        artist: String,
        album: String,
        lines: List<LyricLine>,
        darkStyle: Boolean,
        accentColorInt: Int
    ): Bitmap {
        val width = 1080
        val pad = 88f
        val contentWidth = (width - pad * 2).toInt()
        val bgColor = if (darkStyle) 0xFF161614.toInt() else 0xFFF5F2EA.toInt()
        val cardColor = if (darkStyle) 0xFF21201C.toInt() else 0xFFFFFEFB.toInt()
        val primaryText = if (darkStyle) 0xFFF2EFE6.toInt() else 0xFF22211D.toInt()
        val subText = if (darkStyle) 0xFFA7A295.toInt() else 0xFF6E6A5E.toInt()

        val mainLyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 52f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subLyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subText
            textSize = 34f
        }

        // Measure dynamic height
        var lyricsHeight = 0f
        val layouts = lines.map { line ->
            val mainLayout = StaticLayout.Builder
                .obtain(line.text, 0, line.text.length, mainLyricPaint, contentWidth - 80)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(12f, 1.0f)
                .build()
            val subLayout = line.secondaryText?.takeIf { it.isNotBlank() }?.let { zh ->
                StaticLayout.Builder
                    .obtain(zh, 0, zh.length, subLyricPaint, contentWidth - 80)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(8f, 1.0f)
                    .build()
            }
            lyricsHeight += mainLayout.height + (subLayout?.height?.plus(12f) ?: 0f) + 40f
            mainLayout to subLayout
        }

        val height = (540f + lyricsHeight).toInt().coerceIn(960, 2200)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)

        // Subtle crisp card frame
        val cardRect = RectF(pad, pad, width - pad, height - pad)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor }
        canvas.drawRoundRect(cardRect, 20f, 20f, cardPaint)

        // Top accent rule
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorInt }
        canvas.drawRoundRect(RectF(pad + 44f, pad + 56f, pad + 132f, pad + 66f), 5f, 5f, accentPaint)

        // Quote mark
        val quotePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorInt
            textSize = 84f
            typeface = Typeface.SERIF
        }
        canvas.drawText("“", pad + 40f, pad + 160f, quotePaint)

        // Draw lyrics
        var cursorY = pad + 190f
        layouts.forEach { (mainL, subL) ->
            canvas.save()
            canvas.translate(pad + 44f, cursorY)
            mainL.draw(canvas)
            canvas.restore()
            cursorY += mainL.height + 10f
            if (subL != null) {
                canvas.save()
                canvas.translate(pad + 44f, cursorY)
                subL.draw(canvas)
                canvas.restore()
                cursorY += subL.height + 8f
            }
            cursorY += 28f
        }

        // Divider + track footer
        val footerY = height - pad - 140f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subText
            alpha = 60
            strokeWidth = 2f
        }
        canvas.drawLine(pad + 44f, footerY - 24f, width - pad - 44f, footerY - 24f, linePaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subText
            textSize = 28f
        }
        canvas.drawText(title.take(26), pad + 44f, footerY + 26f, titlePaint)
        canvas.drawText("$artist · $album".take(36), pad + 44f, footerY + 72f, metaPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorInt
            textSize = 24f
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("HELIUM MUSIC", width - pad - 44f, footerY + 72f, brandPaint)

        return bitmap
    }

    fun renderMonthlyReportBitmap(
        data: MonthlyReportData,
        darkStyle: Boolean,
        accentColorInt: Int
    ): Bitmap {
        val width = 1080
        val height = 1620
        val pad = 76f
        val bgColor = if (darkStyle) 0xFF161614.toInt() else 0xFFF5F2EA.toInt()
        val cardColor = if (darkStyle) 0xFF21201C.toInt() else 0xFFFFFEFB.toInt()
        val primaryText = if (darkStyle) 0xFFF2EFE6.toInt() else 0xFF22211D.toInt()
        val subText = if (darkStyle) 0xFFA7A295.toInt() else 0xFF6E6A5E.toInt()

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bgColor)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardColor }
        canvas.drawRoundRect(RectF(pad, pad, width - pad, height - pad), 20f, 20f, cardPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColorInt }
        val monthStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy.MM"))
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorInt
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bigTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 58f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subText
            textSize = 30f
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColorInt
            textSize = 32f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryText
            textSize = 33f
        }

        val left = pad + 48f
        var y = pad + 88f
        canvas.drawText("HELIUM MUSIC · $monthStr", left, y, headerPaint)
        y += 74f
        canvas.drawText("近 30 天听歌小报", left, y, bigTitlePaint)
        y += 46f
        canvas.drawText(data.peakInsight.take(32), left, y, subPaint)
        y += 56f

        // 4 metric tiles (2x2)
        val tileW = (width - pad * 2 - 96f - 24f) / 2f
        val tileH = 148f
        val tileBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val metrics = listOf(
            Triple("${data.totalPlays}", "播放次数", "次"),
            Triple("%.1f".format(data.totalHours), "听歌时长", "小时"),
            Triple("${data.uniqueArtists}", "听过歌手", "位"),
            Triple("${data.streakDays}", "连续听歌", "天")
        )
        metrics.forEachIndexed { idx, (value, label, unit) ->
            val col = idx % 2
            val row = idx / 2
            val tx = left + col * (tileW + 24f)
            val ty = y + row * (tileH + 20f)
            canvas.drawRoundRect(RectF(tx, ty, tx + tileW, ty + tileH), 14f, 14f, tileBg)
            canvas.drawText(label, tx + 28f, ty + 48f, subPaint)
            canvas.drawText("$value $unit", tx + 28f, ty + 114f, bigTitlePaint.apply { textSize = 48f })
        }
        bigTitlePaint.textSize = 58f
        y += tileH * 2 + 68f

        if (data.topArtists.isNotEmpty()) {
            canvas.drawText("最常听的歌手", left, y, sectionPaint)
            y += 46f
            data.topArtists.take(4).forEachIndexed { i, (artist, cnt) ->
                canvas.drawText("${i + 1}. $artist  ·  $cnt 次", left, y, rowPaint)
                y += 46f
            }
            y += 22f
        }

        if (data.topTracks.isNotEmpty()) {
            canvas.drawText("单曲循环榜", left, y, sectionPaint)
            y += 46f
            data.topTracks.take(4).forEachIndexed { i, (label, cnt) ->
                canvas.drawText("${i + 1}. ${label.take(26)} ($cnt)", left, y, rowPaint)
                y += 46f
            }
            y += 22f
        }

        if (!data.aiSummary.isNullOrBlank()) {
            val tag = data.personaTag?.takeIf { it.isNotBlank() } ?: "DeepSeek 乐评"
            canvas.drawText("AI 听歌画像 · $tag", left, y, sectionPaint)
            y += 20f
            val summaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryText
                textSize = 31f
            }
            val layout = StaticLayout.Builder
                .obtain(data.aiSummary, 0, data.aiSummary.length, summaryPaint, (width - pad * 2 - 96f).toInt())
                .setLineSpacing(10f, 1f)
                .build()
            canvas.save()
            canvas.translate(left, y)
            layout.draw(canvas)
            canvas.restore()
        }

        // Bottom accent strip
        canvas.drawRoundRect(
            RectF(left, height - pad - 44f, left + 120f, height - pad - 36f),
            4f,
            4f,
            accentPaint
        )
        return bitmap
    }

    suspend fun saveBitmapToGallery(context: Context, bitmap: Bitmap, fileName: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, "$fileName.png")
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/HeliumMusic")
                    }
                    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: error("无法写入系统相册")
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    } ?: error("无法打开输出流")
                    "已保存至相册 Pictures/HeliumMusic"
                } else {
                    val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
                    val file = File(dir, "$fileName.png")
                    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    "已保存：${file.name}"
                }
            }
        }

    suspend fun shareBitmap(context: Context, bitmap: Bitmap, fileName: String, shareTitle: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "share_cards").apply { mkdirs() }
                val file = File(dir, "$fileName.png")
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, shareTitle).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                withContext(Dispatchers.Main) {
                    context.startActivity(chooser)
                }
            }
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricPosterSheet(
    track: Track,
    lines: List<LyricLine>,
    initialActiveIndex: Int,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val safeActive = initialActiveIndex.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
    val initialSelected = remember(track.id, safeActive) {
        if (lines.isNotEmpty()) setOf(safeActive) else emptySet()
    }
    var selectedIndices by remember(track.id, safeActive) { mutableStateOf(initialSelected) }
    var darkCard by remember { mutableStateOf(false) }
    val accentColor = SaltTheme.colors.highlight
    val accentInt = accentColor.toArgb()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = (safeActive - 1).coerceAtLeast(0)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SaltTheme.colors.subBackground,
        shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("歌词海报预览", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        "已默认选中当前句，可增减 1~6 句（当前 ${selectedIndices.size} 句）",
                        color = SaltTheme.colors.subText,
                        fontSize = 11.sp
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterPill(label = "暖沙浅色", selected = !darkCard, onClick = { darkCard = false })
                    FilterPill(label = "炭黑深色", selected = darkCard, onClick = { darkCard = true })
                }
            }

            // Live WYSIWYG Poster Preview Card
            val previewLines = selectedIndices.sorted().mapNotNull { lines.getOrNull(it) }
            val previewOuterBg = if (darkCard) Color(0xFF161614) else Color(0xFFF5F2EA)
            val previewCardBg = if (darkCard) Color(0xFF21201C) else Color(0xFFFFFEFB)
            val previewMainText = if (darkCard) Color(0xFFF2EFE6) else Color(0xFF22211D)
            val previewSubText = if (darkCard) Color(0xFFA7A295) else Color(0xFF6E6A5E)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(previewOuterBg)
                    .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(8.dp))
                    .padding(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(previewCardBg)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .heightIn(min = 3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accentColor)
                    )
                    Text(
                        text = "“",
                        color = accentColor,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (previewLines.isEmpty()) {
                        Text(
                            text = "请在下方勾选至少一句歌词",
                            color = previewSubText,
                            fontSize = 13.sp
                        )
                    } else {
                        previewLines.forEach { pLine ->
                            Text(
                                text = pLine.text,
                                color = previewMainText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            pLine.secondaryText?.takeIf { it.isNotBlank() }?.let { zh ->
                                Text(
                                    text = zh,
                                    color = previewSubText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .heightIn(min = 1.dp)
                            .background(previewSubText.copy(alpha = 0.2f))
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = previewMainText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} · ${track.album}",
                                color = previewSubText,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "HELIUM MUSIC",
                            color = accentColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 190.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SaltTheme.colors.background)
                    .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(8.dp))
                    .padding(vertical = 4.dp)
            ) {
                itemsIndexed(lines) { idx, line ->
                    val checked = idx in selectedIndices
                    val isCurrentLine = idx == safeActive
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCurrentLine) accentColor.copy(alpha = 0.08f) else Color.Transparent)
                            .clickable {
                                selectedIndices = if (checked) {
                                    selectedIndices - idx
                                } else if (selectedIndices.size < 6) {
                                    selectedIndices + idx
                                } else selectedIndices
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = if (checked) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isCurrentLine) "▶ ${line.text}" else line.text,
                                color = if (isCurrentLine) accentColor else SaltTheme.colors.text,
                                fontSize = 13.sp,
                                fontWeight = if (checked || isCurrentLine) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            line.secondaryText?.takeIf { it.isNotBlank() }?.let { zh ->
                                Text(
                                    text = zh,
                                    color = SaltTheme.colors.subText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val chosenLines = selectedIndices.sorted().mapNotNull { lines.getOrNull(it) }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SaltTheme.colors.background)
                        .border(Dp.Hairline, SaltTheme.colors.highlight, RoundedCornerShape(6.dp))
                        .clickable(enabled = chosenLines.isNotEmpty()) {
                            scope.launch {
                                val bmp = ShareCardGenerator.renderLyricPosterBitmap(
                                    title = track.title,
                                    artist = track.artist,
                                    album = track.album,
                                    lines = chosenLines,
                                    darkStyle = darkCard,
                                    accentColorInt = accentInt
                                )
                                val res = ShareCardGenerator.saveBitmapToGallery(
                                    context,
                                    bmp,
                                    "helium_lyric_${System.currentTimeMillis()}"
                                )
                                onFeedback(res.fold({ it }, { "保存失败：${it.message}" }))
                                onDismiss()
                            }
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = SaltTheme.colors.highlight,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("保存到相册", color = SaltTheme.colors.highlight, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SaltTheme.colors.highlight)
                        .clickable(enabled = chosenLines.isNotEmpty()) {
                            scope.launch {
                                val bmp = ShareCardGenerator.renderLyricPosterBitmap(
                                    title = track.title,
                                    artist = track.artist,
                                    album = track.album,
                                    lines = chosenLines,
                                    darkStyle = darkCard,
                                    accentColorInt = accentInt
                                )
                                ShareCardGenerator.shareBitmap(
                                    context,
                                    bmp,
                                    "helium_lyric_share",
                                    "分享歌词海报"
                                )
                                onDismiss()
                            }
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        tint = SaltTheme.colors.onHighlight,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("分享海报", color = SaltTheme.colors.onHighlight, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyReportSheet(
    report: MonthlyReportData,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var darkCard by remember { mutableStateOf(false) }
    val accentInt = SaltTheme.colors.highlight.toArgb()
    val cardShape = RoundedCornerShape(8.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SaltTheme.colors.subBackground,
        shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("近 30 天听歌小报", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterPill(label = "暖沙浅色", selected = !darkCard, onClick = { darkCard = false })
                    FilterPill(label = "炭黑深色", selected = darkCard, onClick = { darkCard = true })
                }
            }

            // Crisp live preview card
            val previewBg = if (darkCard) Color(0xFF1A1916) else Color(0xFFF5F2EA)
            val previewText = if (darkCard) Color(0xFFF2EFE6) else Color(0xFF22211D)
            val previewSub = if (darkCard) Color(0xFFA7A295) else Color(0xFF6E6A5E)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(cardShape)
                    .background(previewBg)
                    .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "HELIUM MUSIC · 听歌月报",
                    color = SaltTheme.colors.highlight,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "共播放 ${report.totalPlays} 次 · ${"%.1f".format(report.totalHours)} 小时 · 连续 ${report.streakDays} 天",
                    color = previewText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                if (report.topArtists.isNotEmpty()) {
                    Text(
                        text = "最常听歌手：${report.topArtists.take(3).joinToString(" / ") { it.first }}",
                        color = previewSub,
                        fontSize = 12.sp
                    )
                }
                if (report.topTracks.isNotEmpty()) {
                    Text(
                        text = "循环单曲：${report.topTracks.first().first}",
                        color = previewSub,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!report.aiSummary.isNullOrBlank()) {
                    Text(
                        text = "「${report.personaTag ?: "AI 点评"}」${report.aiSummary}",
                        color = previewText,
                        fontSize = 12.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SaltTheme.colors.background)
                        .border(Dp.Hairline, SaltTheme.colors.highlight, RoundedCornerShape(6.dp))
                        .clickable {
                            scope.launch {
                                val bmp = ShareCardGenerator.renderMonthlyReportBitmap(report, darkCard, accentInt)
                                val res = ShareCardGenerator.saveBitmapToGallery(
                                    context,
                                    bmp,
                                    "helium_monthly_${System.currentTimeMillis()}"
                                )
                                onFeedback(res.fold({ it }, { "保存失败：${it.message}" }))
                                onDismiss()
                            }
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = SaltTheme.colors.highlight,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("保存月报图", color = SaltTheme.colors.highlight, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(SaltTheme.colors.highlight)
                        .clickable {
                            scope.launch {
                                val bmp = ShareCardGenerator.renderMonthlyReportBitmap(report, darkCard, accentInt)
                                ShareCardGenerator.shareBitmap(context, bmp, "helium_monthly_share", "分享听歌月报")
                                onDismiss()
                            }
                        }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        tint = SaltTheme.colors.onHighlight,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("分享月报", color = SaltTheme.colors.onHighlight, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}
