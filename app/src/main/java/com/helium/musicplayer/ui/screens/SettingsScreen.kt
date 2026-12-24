package com.helium.musicplayer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.helium.musicplayer.BuildConfig
import com.helium.musicplayer.core.model.AppColorTheme
import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.ThemeMode
import com.helium.musicplayer.data.AppPreferences
import com.helium.musicplayer.data.db.OfflineTrackEntity
import com.helium.musicplayer.ui.components.FilterPill
import com.helium.musicplayer.ui.components.formatFileSize
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonType
import com.moriafly.salt.ui.Item
import com.moriafly.salt.ui.ItemArrowType
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.ItemEditPassword
import com.moriafly.salt.ui.ItemInfo
import com.moriafly.salt.ui.ItemInfoType
import com.moriafly.salt.ui.ItemOuterTitle
import com.moriafly.salt.ui.ItemSwitcher
import com.moriafly.salt.ui.ItemValue
import com.moriafly.salt.ui.RoundedColumn
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.TitleBar
import com.moriafly.salt.ui.UnstableSaltUiApi
import kotlinx.coroutines.launch

@OptIn(UnstableSaltUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    hasLocalAudioPermission: Boolean,
    streamCacheSizeBytes: Long,
    coverCacheSizeBytes: Long,
    offlineTracks: List<OfflineTrackEntity>,
    onBack: () -> Unit = {},
    onAddServer: () -> Unit,
    onEditServer: (ServerConfig) -> Unit,
    onToggleLocalEnabled: (Boolean) -> Unit,
    onRequestLocalPermission: () -> Unit,
    onRescanLocal: () -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectColorTheme: (AppColorTheme) -> Unit,
    onToggleDynamicPlayerBg: (Boolean) -> Unit,
    onSelectReplayGainMode: (ReplayGainMode) -> Unit,
    onToggleBluetoothLyrics: (Boolean) -> Unit,
    onToggleOfflineMode: (Boolean) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onSelectCrossfadeSec: (Int) -> Unit,
    onToggleLyricAlignmentLeft: (Boolean) -> Unit,
    onSelectCacheLimitMb: (Int) -> Unit,
    onClearStreamCache: () -> Unit,
    onClearCoverCache: () -> Unit,
    onClearAllOffline: () -> Unit,
    onSaveDeepSeekConfig: (apiKey: String, baseUrl: String, model: String, candidateLimit: Int) -> Unit,
    onTestDeepSeekConnection: suspend (apiKey: String, baseUrl: String, model: String) -> Result<String>,
    updateState: com.helium.musicplayer.ui.UpdateUiState,
    onCheckForUpdates: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var dsApiKey by remember(preferences.deepSeekApiKey) { mutableStateOf(preferences.deepSeekApiKey) }
    var dsBaseUrl by remember(preferences.deepSeekBaseUrl) { mutableStateOf(preferences.deepSeekBaseUrl) }
    var dsModel by remember(preferences.deepSeekModel) { mutableStateOf(preferences.deepSeekModel) }
    var dsCandidateLimit by remember(preferences.deepSeekCandidateLimit) {
        mutableIntStateOf(preferences.deepSeekCandidateLimit)
    }
    var showAdvancedAi by remember { mutableStateOf(false) }
    var isTestingAi by remember { mutableStateOf(false) }
    var aiTestMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SaltTheme.colors.background)
            .verticalScroll(rememberScrollState())
    ) {
        TitleBar(
            onBack = onBack,
            text = "音乐源与设置",
            showBackBtn = true
        )

        ItemOuterTitle(text = "远程音乐源（Navidrome / Jellyfin / WebDAV）")
        RoundedColumn {
            if (preferences.servers.isEmpty()) {
                Item(
                    onClick = onAddServer,
                    text = "添加远程音乐服务器",
                    sub = "支持 Navidrome (OpenSubsonic)、Jellyfin 与 WebDAV",
                    iconPainter = rememberVectorPainter(Icons.Rounded.Add)
                )
            } else {
                preferences.servers.forEachIndexed { idx, server ->
                    Item(
                        onClick = { onEditServer(server) },
                        text = server.name.ifBlank { server.type.displayLabel },
                        sub = buildString {
                            append(server.baseUrl)
                            if (server.localBaseUrl.isNotBlank()) append(" · 含局域网地址")
                            append(" · ")
                            append(if (server.enabled) "已启用" else "已停用")
                        },
                        iconPainter = rememberVectorPainter(Icons.Rounded.Cloud),
                        tag = server.type.displayLabel
                    )
                    if (idx < preferences.servers.lastIndex) {
                        ItemDivider()
                    }
                }
                ItemDivider()
                Item(
                    onClick = onAddServer,
                    text = "添加更多远程音乐服务器",
                    iconPainter = rememberVectorPainter(Icons.Rounded.Add)
                )
            }
        }

        ItemOuterTitle(text = "AI 智能歌单（DeepSeek）")
        RoundedColumn {
            Item(
                onClick = { showAdvancedAi = !showAdvancedAi },
                text = if (preferences.hasDeepSeekConfigured) "DeepSeek 已配置" else "配置 DeepSeek API",
                sub = if (preferences.hasDeepSeekConfigured) {
                    "模型：${preferences.deepSeekModel} · 候选池上限 ${preferences.deepSeekCandidateLimit} 首（点击展开高级选项）"
                } else {
                    "填写 API Key 后可根据常听曲目或场景自动策划歌单与听歌点评"
                },
                iconPainter = rememberVectorPainter(Icons.Rounded.AutoAwesome),
                tag = if (preferences.hasDeepSeekConfigured) "已启用" else null
            )
            ItemDivider()
            ItemEditPassword(
                text = dsApiKey,
                onChange = { dsApiKey = it },
                hint = "DeepSeek API Key（sk-...）"
            )
            if (showAdvancedAi) {
                ItemDivider()
                ItemEdit(
                    text = dsBaseUrl,
                    onChange = { dsBaseUrl = it },
                    hint = "接口地址（默认 https://api.deepseek.com）"
                )
                ItemDivider()
                ItemEdit(
                    text = dsModel,
                    onChange = { dsModel = it },
                    hint = "模型名称（如 deepseek-chat / deepseek-reasoner）"
                )
            }
            ItemDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "AI 选曲候选池上限（越大覆盖越全，单次消耗约 0.01 元）",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(300, 450, 500).forEach { limit ->
                        FilterPill(
                            label = "$limit 首",
                            selected = dsCandidateLimit == limit,
                            onClick = { dsCandidateLimit = limit },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (!isTestingAi) {
                                scope.launch {
                                    isTestingAi = true
                                    aiTestMessage = null
                                    val res = onTestDeepSeekConnection(dsApiKey, dsBaseUrl, dsModel)
                                    isTestingAi = false
                                    aiTestMessage = res.fold(
                                        onSuccess = { true to it },
                                        onFailure = { false to (it.message ?: "连接失败") }
                                    )
                                }
                            }
                        },
                        text = if (isTestingAi) "测试中..." else "测试连接",
                        type = ButtonType.Sub,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            onSaveDeepSeekConfig(dsApiKey, dsBaseUrl, dsModel, dsCandidateLimit)
                        },
                        text = "保存配置",
                        type = ButtonType.Highlight,
                        modifier = Modifier.weight(1f)
                    )
                }
                aiTestMessage?.let { (ok, msg) ->
                    ItemInfo(
                        text = msg,
                        infoType = if (ok) ItemInfoType.Success else ItemInfoType.Warning
                    )
                }
            }
        }

        ItemOuterTitle(text = "多主题与外观")
        RoundedColumn {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "明暗模式",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterPill(
                            label = mode.label,
                            selected = preferences.themeMode == mode,
                            onClick = { onSelectThemeMode(mode) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "主题配色",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppColorTheme.entries.forEach { palette ->
                        val selected = preferences.colorTheme == palette
                        val swatchColor = Color(
                            if (SaltTheme.configs.isDarkTheme) palette.darkAccentHex
                            else palette.lightAccentHex
                        )
                        val swatchShape = RoundedCornerShape(6.dp)
                        Row(
                            modifier = Modifier
                                .clip(swatchShape)
                                .background(
                                    if (selected) swatchColor.copy(alpha = 0.16f)
                                    else SaltTheme.colors.background
                                )
                                .border(
                                    width = if (selected) 1.5.dp else Dp.Hairline,
                                    color = if (selected) swatchColor else SaltTheme.colors.stroke,
                                    shape = swatchShape
                                )
                                .clickable { onSelectColorTheme(palette) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                            )
                            Text(
                                text = palette.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) swatchColor else SaltTheme.colors.text
                            )
                        }
                    }
                }
            }
            ItemDivider()
            ItemSwitcher(
                state = preferences.dynamicPlayerBackground,
                onChange = onToggleDynamicPlayerBg,
                text = "播放页封面取色流光背景",
                sub = "根据当前专辑封面主色调动态渲染柔和渐变背景"
            )
            ItemDivider()
            ItemSwitcher(
                state = preferences.lyricAlignmentLeft,
                onChange = onToggleLyricAlignmentLeft,
                text = "歌词居左大字呼吸排版",
                sub = "开启后采用 Apple Music 风格居左大字排版，关闭为居中排版"
            )
        }

        ItemOuterTitle(text = "音频与系统集成")
        RoundedColumn {
            ItemSwitcher(
                state = preferences.offlineModeEnabled,
                onChange = onToggleOfflineMode,
                text = "纯离线模式",
                sub = "仅展示本地歌曲、已下载及已缓存的远程曲目，零网络请求无报错"
            )
            ItemDivider()
            ItemSwitcher(
                state = preferences.autoplayEnabled,
                onChange = onToggleAutoplay,
                text = "播完自动续播 (Autoplay ∞)",
                sub = "队列即将播完时自动衔接 Navidrome / 曲库相似歌曲，音乐不断档"
            )
            ItemDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "切歌淡入淡出 (Crossfade)",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0 to "关闭", 2 to "2 秒", 4 to "4 秒", 6 to "6 秒").forEach { (sec, label) ->
                        FilterPill(
                            label = label,
                            selected = preferences.crossfadeDurationSec == sec,
                            onClick = { onSelectCrossfadeSec(sec) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            ItemDivider()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "ReplayGain 音量均衡",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReplayGainMode.entries.forEach { mode ->
                        FilterPill(
                            label = mode.label,
                            selected = preferences.replayGainMode == mode,
                            onClick = { onSelectReplayGainMode(mode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            ItemDivider()
            ItemSwitcher(
                state = preferences.bluetoothLyricsEnabled,
                onChange = onToggleBluetoothLyrics,
                text = "蓝牙 / 车载歌词推送",
                sub = "播放同步歌词时通过媒体元数据向蓝牙耳机或车机推送实时歌词"
            )
        }

        ItemOuterTitle(text = "缓存与离线下载")
        RoundedColumn {
            val offlineBytes = offlineTracks.sumOf { it.fileSizeBytes }
            Item(
                onClick = onClearStreamCache,
                text = "清理流媒体播放缓存",
                sub = "当前已缓存 ${formatFileSize(streamCacheSizeBytes)}（边听边自动缓存，上限 ${preferences.streamCacheLimitMb} MB）",
                iconPainter = rememberVectorPainter(Icons.Rounded.DeleteSweep),
                arrowType = ItemArrowType.None
            )
            ItemDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(512, 1024, 2048, 4096).forEach { mb ->
                    val label = if (mb >= 1024) "${mb / 1024} GB" else "$mb MB"
                    FilterPill(
                        label = label,
                        selected = preferences.streamCacheLimitMb == mb,
                        onClick = { onSelectCacheLimitMb(mb) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            ItemDivider()
            Item(
                onClick = onClearCoverCache,
                text = "清理封面图片缓存",
                sub = "当前已缓存 ${formatFileSize(coverCacheSizeBytes)}（内存 + 256 MB 磁盘持久缓存，跨内外网复用）",
                iconPainter = rememberVectorPainter(Icons.Rounded.DeleteSweep),
                arrowType = ItemArrowType.None
            )
            ItemDivider()
            Item(
                onClick = onClearAllOffline,
                text = "管理离线下载文件",
                sub = "已离线保存 ${offlineTracks.size} 首歌曲 · 共 ${formatFileSize(offlineBytes)}（点击清空）",
                iconPainter = rememberVectorPainter(Icons.Rounded.DownloadDone),
                arrowType = ItemArrowType.None
            )
        }

        ItemOuterTitle(text = "本地音乐")
        RoundedColumn {
            ItemSwitcher(
                state = preferences.localEnabled,
                onChange = onToggleLocalEnabled,
                text = "启用本地音乐库",
                sub = "扫描本地音频并自动读取同目录 .lrc 及 FLAC/MP3 内嵌歌词"
            )
            ItemDivider()
            if (!hasLocalAudioPermission) {
                Item(
                    onClick = onRequestLocalPermission,
                    text = "授予本地音频读取权限",
                    sub = "尚未获取存储权限，点击授权",
                    iconPainter = rememberVectorPainter(Icons.Rounded.FolderOpen)
                )
            } else {
                Item(
                    onClick = onRescanLocal,
                    text = "重新扫描本地曲库",
                    sub = "已授权，点击刷新媒体库索引",
                    iconPainter = rememberVectorPainter(Icons.Rounded.Refresh),
                    arrowType = ItemArrowType.None
                )
            }
        }

        ItemOuterTitle(text = "关于 Helium Music")
        RoundedColumn {
            Item(
                onClick = onCheckForUpdates,
                text = if (updateState.isChecking) "正在检查更新..." else "检查更新（GitHub Release）",
                sub = updateState.statusText
                    ?: "当前版本 v${BuildConfig.VERSION_NAME}，点击检查最新版本",
                tag = if (updateState.updateInfo?.hasUpdate == true) {
                    updateState.updateInfo.latestVersion
                } else null,
                iconPainter = rememberVectorPainter(Icons.Rounded.Refresh)
            )
            ItemDivider()
            ItemValue(
                text = "版本",
                sub = "${BuildConfig.VERSION_NAME} (Android · 含桌面小组件与 Android Auto 支持)"
            )
            ItemDivider()
            ItemValue(
                text = "支持协议",
                sub = "本地 MediaStore · Navidrome / OpenSubsonic · Jellyfin · WebDAV"
            )
            ItemDivider()
            ItemValue(
                text = "技术栈",
                sub = "Kotlin · Jetpack Compose · Salt UI · Media3 · Room"
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
