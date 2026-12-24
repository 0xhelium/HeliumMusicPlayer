package com.helium.musicplayer.ui.components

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.ui.AiPlaylistUiState
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonType
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.ItemInfo
import com.moriafly.salt.ui.ItemInfoType
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi

private val QuickScenePresets = listOf(
    "常听专属" to "",
    "深夜专注" to "适合深夜安静专注工作或阅读的耐听曲目，节奏舒缓不吵闹",
    "雨天通勤" to "适合雨天通勤路上的温柔、有氛围感的歌曲",
    "宝藏拾遗" to "帮我从曲库里挖掘平时听得少但和我常听品味很搭的宝藏好歌",
    "轻松放空" to "轻松治愈、旋律舒服、适合下班放空心情的歌",
    "高燃节奏" to "节奏明快、情绪饱满、适合运动或提神的歌曲"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, UnstableSaltUiApi::class)
@Composable
fun AiPlaylistSheet(
    state: AiPlaylistUiState,
    isConfigured: Boolean,
    candidateLimit: Int,
    writableSources: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onGenerate: (scenePrompt: String?, targetCount: Int) -> Unit,
    onRefine: (instruction: String) -> Unit = {},
    onRemovePick: (trackId: String) -> Unit = {},
    onPlayTracks: (List<Track>, Int) -> Unit,
    onSaveToServer: (sourceId: String, title: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var sceneInput by remember { mutableStateOf("") }
    var refineInput by remember { mutableStateOf("") }
    var selectedPreset by remember { mutableStateOf("常听专属") }
    var targetCount by remember { mutableIntStateOf(25) }
    var selectedSourceId by remember(writableSources) {
        mutableStateOf(writableSources.firstOrNull()?.first.orEmpty())
    }

    val cardShape = RoundedCornerShape(8.dp)
    val chipShape = RoundedCornerShape(6.dp)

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
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(chipShape)
                        .background(SaltTheme.colors.highlight.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = SaltTheme.colors.highlight,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DeepSeek 智能歌单",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    Text(
                        text = "从真实曲库中分层抽样最多 $candidateLimit 首候选，零幻觉选曲",
                        color = SaltTheme.colors.subText,
                        fontSize = 11.sp
                    )
                }
            }

            if (!isConfigured) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(SaltTheme.colors.background)
                        .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "尚未配置 DeepSeek API Key",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    Text(
                        text = "前往「设置 → AI 智能歌单 (DeepSeek)」填写 API Key 后，即可结合你的常听记录与自定义场景一键生成专属歌单，并支持直接保存到 Navidrome。",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenSettings()
                        },
                        text = "前往设置填写 API Key",
                        type = ButtonType.Highlight,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                return@ModalBottomSheet
            }

            // Quick scene presets
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                QuickScenePresets.forEach { (label, prompt) ->
                    FilterPill(
                        label = label,
                        selected = selectedPreset == label,
                        onClick = {
                            selectedPreset = label
                            sceneInput = prompt
                        }
                    )
                }
            }

            // Optional custom prompt input
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(chipShape)
                    .background(SaltTheme.colors.background)
                    .border(Dp.Hairline, SaltTheme.colors.stroke, chipShape)
            ) {
                ItemEdit(
                    text = sceneInput,
                    onChange = {
                        sceneInput = it
                        if (QuickScenePresets.none { p -> p.second == it }) {
                            selectedPreset = ""
                        }
                    },
                    hint = "留空则按常听口味生成，或输入心情/场景（如：下班散步听的舒缓老歌）"
                )
            }

            // Target song count + Generate button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(20, 25, 35).forEach { count ->
                    FilterPill(
                        label = "${count}首",
                        selected = targetCount == count,
                        onClick = { targetCount = count }
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier
                        .clip(chipShape)
                        .background(
                            if (state.isGenerating) SaltTheme.colors.highlight.copy(alpha = 0.5f)
                            else SaltTheme.colors.highlight
                        )
                        .clickable(enabled = !state.isGenerating) {
                            onGenerate(sceneInput.trim().takeIf { it.isNotEmpty() }, targetCount)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (state.playlist != null) Icons.Rounded.Refresh else Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = SaltTheme.colors.onHighlight,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = when {
                            state.isGenerating -> "策展中..."
                            state.playlist != null -> "换一批"
                            else -> "生成歌单"
                        },
                        color = SaltTheme.colors.onHighlight,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (state.isGenerating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(SaltTheme.colors.background)
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        color = SaltTheme.colors.highlight,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "DeepSeek 正在从 ${state.candidatePoolSizeHint} 首曲库候选中为您挑歌...",
                        color = SaltTheme.colors.subText,
                        fontSize = 13.sp
                    )
                }
            }

            var showDiagnosticDialog by remember { mutableStateOf(false) }

            state.error?.let { err ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ItemInfo(
                        text = err,
                        infoType = ItemInfoType.Warning
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "查看详细诊断日志",
                            color = SaltTheme.colors.highlight,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(chipShape)
                                .background(SaltTheme.colors.highlight.copy(alpha = 0.12f))
                                .clickable { showDiagnosticDialog = true }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            if (showDiagnosticDialog) {
                AiDiagnosticsLogDialog(onDismiss = { showDiagnosticDialog = false })
            }

            state.savedBanner?.let { msg ->
                ItemInfo(
                    text = msg,
                    infoType = ItemInfoType.Success
                )
            }

            val generated = state.playlist
            if (generated != null && !state.isGenerating) {
                // Generated playlist summary + action bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(SaltTheme.colors.background)
                        .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = generated.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(SaltTheme.colors.highlight.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = generated.moodTag,
                                color = SaltTheme.colors.highlight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Text(
                        text = generated.description,
                        color = SaltTheme.colors.subText,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "从 ${generated.candidatePoolSize} 首曲库候选中精选 ${generated.picks.size} 首",
                        color = SaltTheme.colors.subText,
                        fontSize = 11.sp
                    )

                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(chipShape)
                                .background(SaltTheme.colors.highlight)
                                .clickable {
                                    onPlayTracks(generated.picks.map { it.track }, 0)
                                    onDismiss()
                                }
                                .padding(vertical = 9.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = SaltTheme.colors.onHighlight,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "立即播放",
                                color = SaltTheme.colors.onHighlight,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (writableSources.isNotEmpty()) {
                            val targetSource = selectedSourceId.ifBlank { writableSources.first().first }
                            val matchingCount = generated.picks.count { it.track.sourceId == targetSource }
                            if (matchingCount > 0) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(chipShape)
                                        .background(SaltTheme.colors.subBackground)
                                        .border(Dp.Hairline, SaltTheme.colors.highlight, chipShape)
                                        .clickable(enabled = !state.isSavingToServer) {
                                            onSaveToServer(targetSource, generated.title)
                                        }
                                        .padding(vertical = 9.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BookmarkAdd,
                                        contentDescription = null,
                                        tint = SaltTheme.colors.highlight,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (state.isSavingToServer) "保存中..." else "存为在线歌单",
                                        color = SaltTheme.colors.highlight,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // Conversational incremental refinement bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(chipShape)
                            .background(SaltTheme.colors.background)
                            .border(Dp.Hairline, SaltTheme.colors.stroke, chipShape)
                    ) {
                        ItemEdit(
                            text = refineInput,
                            onChange = { refineInput = it },
                            hint = "追加微调（如：去掉摇滚、节奏再慢一点）"
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(chipShape)
                            .background(
                                if (refineInput.isNotBlank()) SaltTheme.colors.highlight
                                else SaltTheme.colors.background
                            )
                            .border(
                                Dp.Hairline,
                                if (refineInput.isNotBlank()) SaltTheme.colors.highlight else SaltTheme.colors.stroke,
                                chipShape
                            )
                            .clickable(enabled = refineInput.isNotBlank() && !state.isGenerating) {
                                val cmd = refineInput.trim()
                                refineInput = ""
                                onRefine(cmd)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "微调",
                            color = if (refineInput.isNotBlank()) SaltTheme.colors.onHighlight else SaltTheme.colors.subText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                // Track list with AI pick reasons + single-track remove
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .clip(cardShape)
                        .background(SaltTheme.colors.background)
                        .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    val allTracks = generated.picks.map { it.track }
                    itemsIndexed(generated.picks, key = { idx, p -> "${idx}_${p.track.id}" }) { index, pick ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPlayTracks(allTracks, index)
                                    onDismiss()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(
                                url = pick.track.coverArtUrl,
                                cacheKey = pick.track.coverArtKey?.let { "cover:${pick.track.sourceId}:$it" },
                                contentDescription = pick.track.title,
                                cornerRadius = 6.dp,
                                modifier = Modifier.size(42.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pick.track.title,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${pick.track.artist} · ${pick.track.album}",
                                    color = SaltTheme.colors.subText,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "推荐：${pick.reason}",
                                    color = SaltTheme.colors.highlight,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "移出",
                                tint = SaltTheme.colors.subText,
                                modifier = Modifier
                                    .padding(start = 6.dp)
                                    .size(18.dp)
                                    .clickable { onRemovePick(pick.track.id) }
                            )
                        }
                        if (index < generated.picks.lastIndex) {
                            ItemDivider(startIndent = 62.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiDiagnosticsLogDialog(
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val logs by com.helium.musicplayer.data.ai.DeepSeekService.diagnosticLogs.collectAsStateWithLifecycle()
    var copiedHint by remember { mutableStateOf(false) }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SaltTheme.colors.subBackground,
        shape = RoundedCornerShape(8.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("AI 调用诊断日志", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    text = "${logs.size} 条",
                    color = SaltTheme.colors.subText,
                    fontSize = 12.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (copiedHint) {
                    Text(
                        text = "已复制全部日志到剪贴板（不含 API Key）",
                        color = SaltTheme.colors.highlight,
                        fontSize = 11.sp
                    )
                }
                if (logs.isEmpty()) {
                    Text(
                        text = "暂无 AI 调用记录。触发 AI 歌单或场景电台分类后，此处会记录接口地址、HTTP 状态、截断原因与原始返回片段。",
                        color = SaltTheme.colors.subText,
                        fontSize = 12.sp
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        itemsIndexed(logs) { _, entry ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SaltTheme.colors.background)
                                    .border(
                                        Dp.Hairline,
                                        if (entry.success) SaltTheme.colors.stroke else androidx.compose.ui.graphics.Color(0xFFE53935).copy(alpha = 0.5f),
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = entry.formatText(),
                                    fontSize = 11.sp,
                                    color = SaltTheme.colors.text
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (logs.isNotEmpty()) {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            clipboard?.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                    "Helium AI Log",
                                    com.helium.musicplayer.data.ai.DeepSeekService.formatAllDiagnosticLogs()
                                )
                            )
                            copiedHint = true
                        }
                    ) {
                        Text("复制全部", color = SaltTheme.colors.highlight)
                    }
                    androidx.compose.material3.TextButton(
                        onClick = {
                            com.helium.musicplayer.data.ai.DeepSeekService.clearDiagnosticLogs()
                            copiedHint = false
                        }
                    ) {
                        Text("清空", color = SaltTheme.colors.subText)
                    }
                }
                androidx.compose.material3.TextButton(onClick = onDismiss) {
                    Text("关闭", color = SaltTheme.colors.text)
                }
            }
        }
    )
}

