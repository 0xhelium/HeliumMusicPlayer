package com.helium.musicplayer.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.helium.musicplayer.BuildConfig
import com.helium.musicplayer.core.model.AppColorTheme
import com.helium.musicplayer.core.model.LocalScanMode
import com.helium.musicplayer.core.model.MiniPlayerStyle
import com.helium.musicplayer.core.model.PlayerCoverStyle
import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.ThemeMode
import com.helium.musicplayer.data.AppPreferences
import com.helium.musicplayer.data.db.OfflineTrackEntity
import com.helium.musicplayer.source.local.LocalAudioFolderInfo
import com.helium.musicplayer.source.local.LocalMusicSource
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

@OptIn(UnstableSaltUiApi::class, ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    onDiscoverLocalFolders: suspend () -> List<LocalAudioFolderInfo> = { emptyList() },
    onSelectLocalScanMode: (LocalScanMode) -> Unit = {},
    onUpdateLocalIncludedFolders: (List<String>) -> Unit = {},
    onUpdateLocalExcludedFolders: (List<String>) -> Unit = {},
    onSelectLocalMinDurationSec: (Int) -> Unit = {},
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectColorTheme: (AppColorTheme) -> Unit,
    onSelectCoverStyle: (PlayerCoverStyle) -> Unit = {},
    onSelectMiniPlayerStyle: (MiniPlayerStyle) -> Unit = {},
    onToggleDynamicPlayerBg: (Boolean) -> Unit,
    onSelectReplayGainMode: (ReplayGainMode) -> Unit,
    onToggleBluetoothLyrics: (Boolean) -> Unit,
    onToggleVivoOriginOsCard: (Boolean) -> Unit = {},
    onToggleOfflineMode: (Boolean) -> Unit,
    onToggleAutoplay: (Boolean) -> Unit,
    onSelectCrossfadeSec: (Int) -> Unit,
    onToggleLyricAlignmentLeft: (Boolean) -> Unit,
    onUpdateMetadataEnrich: (
        enabled: Boolean?,
        covers: Boolean?,
        lyrics: Boolean?,
        artistInfo: Boolean?,
        useLrclib: Boolean?,
        useItunes: Boolean?,
        useMusicBrainz: Boolean?,
        useDeezer: Boolean?,
        useWikipedia: Boolean?,
        customLyricsApiUrl: String?,
        lastFmApiKey: String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
    onClearMetadataEnrichCache: () -> Unit = {},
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
    val context = LocalContext.current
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

    var showAdvancedMetadata by remember { mutableStateOf(false) }
    var customLyricsUrlInput by remember(preferences.customLyricsApiUrl) {
        mutableStateOf(preferences.customLyricsApiUrl)
    }
    var lastFmKeyInput by remember(preferences.lastFmApiKey) {
        mutableStateOf(preferences.lastFmApiKey)
    }

    var showLocalFolderSheet by remember { mutableStateOf(false) }
    var discoveredFolders by remember { mutableStateOf<List<LocalAudioFolderInfo>>(emptyList()) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val uriStr = treeUri.toString()
            if (preferences.localScanMode == LocalScanMode.EXCLUDE) {
                val rel = LocalMusicSource.extractRelativePathFromTreeUri(uriStr) ?: uriStr
                onUpdateLocalExcludedFolders((preferences.localExcludedFolders + rel).distinct())
            } else {
                if (preferences.localScanMode != LocalScanMode.INCLUDE_ONLY) {
                    onSelectLocalScanMode(LocalScanMode.INCLUDE_ONLY)
                }
                onUpdateLocalIncludedFolders((preferences.localIncludedFolders + uriStr).distinct())
            }
        }
    }

    LaunchedEffect(showLocalFolderSheet) {
        if (showLocalFolderSheet) {
            discoveredFolders = onDiscoverLocalFolders()
        }
    }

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

        ItemOuterTitle(text = "远程音乐源（Navidrome / Jellyfin / WebDAV / Google Drive）")
        RoundedColumn {
            if (preferences.servers.isEmpty()) {
                Item(
                    onClick = onAddServer,
                    text = "添加远程音乐源",
                    sub = "支持 Navidrome、Jellyfin、WebDAV 与 Google Drive",
                    iconPainter = rememberVectorPainter(Icons.Rounded.Add)
                )
            } else {
                preferences.servers.forEachIndexed { idx, server ->
                    Item(
                        onClick = { onEditServer(server) },
                        text = server.name.ifBlank { server.type.displayLabel },
                        sub = buildString {
                            if (server.type == com.helium.musicplayer.core.model.SourceType.GOOGLE_DRIVE) {
                                append(server.googleDriveFolderName.ifBlank { server.googleDriveFolderId.ifBlank { "Google 云盘根目录" } })
                            } else {
                                append(server.baseUrl)
                                if (server.localBaseUrl.isNotBlank()) append(" · 含局域网地址")
                            }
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
                    text = "添加更多远程音乐源",
                    iconPainter = rememberVectorPainter(Icons.Rounded.Add)
                )
            }
        }

        ItemOuterTitle(text = "元数据自动补全（公开免费接口）")
        RoundedColumn {
            ItemSwitcher(
                state = preferences.metadataEnrichEnabled,
                onChange = {
                    onUpdateMetadataEnrich(it, null, null, null, null, null, null, null, null, null, null)
                },
                text = "缺失元数据自动补全",
                sub = "仅在曲库原数据缺失时按需查询公开接口并缓存到本地，不覆盖已有数据"
            )
            if (preferences.metadataEnrichEnabled) {
                ItemDivider()
                ItemSwitcher(
                    state = preferences.enrichCoversEnabled,
                    onChange = {
                        onUpdateMetadataEnrich(null, it, null, null, null, null, null, null, null, null, null)
                    },
                    text = "补全缺失专辑封面",
                    sub = "iTunes Search 高清封面 + MusicBrainz / Cover Art Archive"
                )
                ItemDivider()
                ItemSwitcher(
                    state = preferences.enrichLyricsEnabled,
                    onChange = {
                        onUpdateMetadataEnrich(null, null, it, null, null, null, null, null, null, null, null)
                    },
                    text = "补全缺失同步歌词",
                    sub = "LRCLIB 免费开源 LRC 歌词库（支持自定义接口优先）"
                )
                ItemDivider()
                ItemSwitcher(
                    state = preferences.enrichArtistInfoEnabled,
                    onChange = {
                        onUpdateMetadataEnrich(null, null, null, it, null, null, null, null, null, null, null)
                    },
                    text = "补全歌手头像与简介",
                    sub = "Deezer 公开头像 + 维基百科中文/英文歌手简介"
                )
                ItemDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "启用的公开接口（点击切换）",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterPill(
                            label = "LRCLIB 歌词",
                            selected = preferences.enrichUseLrclib,
                            onClick = {
                                onUpdateMetadataEnrich(null, null, null, null, !preferences.enrichUseLrclib, null, null, null, null, null, null)
                            }
                        )
                        FilterPill(
                            label = "iTunes 封面",
                            selected = preferences.enrichUseItunes,
                            onClick = {
                                onUpdateMetadataEnrich(null, null, null, null, null, !preferences.enrichUseItunes, null, null, null, null, null)
                            }
                        )
                        FilterPill(
                            label = "MusicBrainz",
                            selected = preferences.enrichUseMusicBrainz,
                            onClick = {
                                onUpdateMetadataEnrich(null, null, null, null, null, null, !preferences.enrichUseMusicBrainz, null, null, null, null)
                            }
                        )
                        FilterPill(
                            label = "Deezer 头像",
                            selected = preferences.enrichUseDeezer,
                            onClick = {
                                onUpdateMetadataEnrich(null, null, null, null, null, null, null, !preferences.enrichUseDeezer, null, null, null)
                            }
                        )
                        FilterPill(
                            label = "维基百科简介",
                            selected = preferences.enrichUseWikipedia,
                            onClick = {
                                onUpdateMetadataEnrich(null, null, null, null, null, null, null, null, !preferences.enrichUseWikipedia, null, null)
                            }
                        )
                    }
                }
                ItemDivider()
                Item(
                    onClick = { showAdvancedMetadata = !showAdvancedMetadata },
                    text = "自定义接口 / Last.fm Key（可选）",
                    sub = if (preferences.customLyricsApiUrl.isNotBlank() || preferences.lastFmApiKey.isNotBlank()) {
                        "已配置扩展元数据接口（点击展开编辑）"
                    } else {
                        "选填自定义 LRC 歌词网关或 Last.fm API Key"
                    },
                    iconPainter = rememberVectorPainter(Icons.Rounded.Public)
                )
                if (showAdvancedMetadata) {
                    ItemDivider()
                    ItemEdit(
                        text = customLyricsUrlInput,
                        onChange = { customLyricsUrlInput = it },
                        hint = "自定义歌词 URL（支持 {title} {artist} {album}）"
                    )
                    ItemDivider()
                    ItemEditPassword(
                        text = lastFmKeyInput,
                        onChange = { lastFmKeyInput = it },
                        hint = "可选 Last.fm API Key"
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = {
                                onUpdateMetadataEnrich(
                                    null, null, null, null, null, null, null, null, null,
                                    customLyricsUrlInput,
                                    lastFmKeyInput
                                )
                            },
                            text = "保存接口配置",
                            type = ButtonType.Highlight
                        )
                    }
                }
                ItemDivider()
                Item(
                    onClick = onClearMetadataEnrichCache,
                    text = "清空已补全元数据缓存",
                    sub = "清空本地缓存的公开接口封面、歌词与歌手简介",
                    iconPainter = rememberVectorPainter(Icons.Rounded.DeleteSweep),
                    arrowType = ItemArrowType.None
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
                    "填写 API Key 后可根据常听曲目或场景自动策划歌单、翻译歌词与听歌点评"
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
            ItemDivider()
            var showAiLogsDialog by remember { mutableStateOf(false) }
            Item(
                onClick = { showAiLogsDialog = true },
                text = "查看 AI 调用诊断日志",
                sub = "排查 DeepSeek 歌单生成报错、查看原始返回与复制日志",
                iconPainter = rememberVectorPainter(Icons.Rounded.AutoAwesome)
            )
            if (showAiLogsDialog) {
                com.helium.musicplayer.ui.components.AiDiagnosticsLogDialog(
                    onDismiss = { showAiLogsDialog = false }
                )
            }
        }

        ItemOuterTitle(text = "多主题与播放页外观")
        RoundedColumn {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "播放页封面样式（也可在播放页右上角实时切换）",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlayerCoverStyle.entries.forEach { style ->
                        FilterPill(
                            label = style.label,
                            selected = preferences.playerCoverStyle == style,
                            onClick = { onSelectCoverStyle(style) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "悬浮播放条（Music Bar）样式",
                    color = SaltTheme.colors.subText,
                    style = SaltTheme.textStyles.sub
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MiniPlayerStyle.entries.forEach { style ->
                        FilterPill(
                            label = style.label,
                            selected = preferences.miniPlayerStyle == style,
                            onClick = { onSelectMiniPlayerStyle(style) }
                        )
                    }
                }
                Text(
                    text = preferences.miniPlayerStyle.subtitle,
                    color = SaltTheme.colors.subText,
                    fontSize = 11.sp
                )

                Spacer(modifier = Modifier.height(2.dp))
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
            ItemDivider()
            ItemSwitcher(
                state = preferences.vivoOriginOsCardEnabled,
                onChange = onToggleVivoOriginOsCard,
                text = "vivo 原子随身听 / 原子岛适配",
                sub = "通过 vivo 私有协作协议同步歌词、当前队列、收藏与循环模式（vivo/iQOO 推荐开启）"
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

        ItemOuterTitle(text = "本地音乐与指定扫描目录")
        RoundedColumn {
            ItemSwitcher(
                state = preferences.localEnabled,
                onChange = onToggleLocalEnabled,
                text = "启用本地音乐库",
                sub = "扫描本地音频并自动读取同目录 .lrc 及 FLAC/MP3 内嵌歌词"
            )
            if (preferences.localEnabled) {
                ItemDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "目录扫描模式",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LocalScanMode.entries.forEach { mode ->
                            FilterPill(
                                label = mode.label,
                                selected = preferences.localScanMode == mode,
                                onClick = { onSelectLocalScanMode(mode) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Text(
                        text = "过滤短音频（屏蔽微信语音、铃声与提示音）",
                        color = SaltTheme.colors.subText,
                        style = SaltTheme.textStyles.sub
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0 to "不限", 15 to "15秒+", 30 to "30秒+", 60 to "60秒+").forEach { (sec, label) ->
                            FilterPill(
                                label = label,
                                selected = preferences.localMinDurationSec == sec,
                                onClick = { onSelectLocalMinDurationSec(sec) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                ItemDivider()
                val activeList = when (preferences.localScanMode) {
                    LocalScanMode.INCLUDE_ONLY -> preferences.localIncludedFolders
                    LocalScanMode.EXCLUDE -> preferences.localExcludedFolders
                    LocalScanMode.ALL -> emptyList()
                }
                Item(
                    onClick = { showLocalFolderSheet = true },
                    text = "管理本地扫描目录",
                    sub = when (preferences.localScanMode) {
                        LocalScanMode.ALL -> "当前扫描全部目录 · 点击可快速勾选指定或排除目录"
                        LocalScanMode.INCLUDE_ONLY -> if (activeList.isEmpty()) "白名单未选目录（暂按全部扫描）" else "仅扫描已选的 ${activeList.size} 个目录"
                        LocalScanMode.EXCLUDE -> if (activeList.isEmpty()) "尚未排除任何目录" else "已排除 ${activeList.size} 个目录"
                    },
                    iconPainter = rememberVectorPainter(Icons.Rounded.CreateNewFolder)
                )
            }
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
                    sub = "已授权，点击按当前目录规则刷新本地索引",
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
                sub = "本地指定目录 · Navidrome · Jellyfin · WebDAV"
            )
            ItemDivider()
            ItemValue(
                text = "技术栈",
                sub = "Kotlin · Jetpack Compose · Salt UI · Media3 · Room"
            )
        }

        Spacer(modifier = Modifier.height(92.dp))
    }

    if (showLocalFolderSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLocalFolderSheet = false },
            containerColor = SaltTheme.colors.subBackground,
            shape = RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)
        ) {
            val isExcludeMode = preferences.localScanMode == LocalScanMode.EXCLUDE
            val selectedFolders = if (isExcludeMode) preferences.localExcludedFolders else preferences.localIncludedFolders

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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isExcludeMode) "排除以下目录（黑名单）" else "仅扫描以下目录（白名单）",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                        Text(
                            text = "勾选已有音频文件夹，或从系统文件管理器添加任意目录",
                            color = SaltTheme.colors.subText,
                            fontSize = 11.sp
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterPill(
                        label = "白名单（仅扫描）",
                        selected = !isExcludeMode,
                        onClick = { onSelectLocalScanMode(LocalScanMode.INCLUDE_ONLY) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterPill(
                        label = "黑名单（排除）",
                        selected = isExcludeMode,
                        onClick = { onSelectLocalScanMode(LocalScanMode.EXCLUDE) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Custom SAF directories already added
                val safEntries = selectedFolders.filter { it.startsWith("content://") }
                if (safEntries.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "已添加的自定义 SAF 目录（支持 .nomedia 与 SD 卡）",
                            color = SaltTheme.colors.subText,
                            fontSize = 11.sp
                        )
                        safEntries.forEach { uriStr ->
                            val label = LocalMusicSource.extractRelativePathFromTreeUri(uriStr)
                                ?: uriStr.substringAfterLast("%3A").ifBlank { "自定义目录" }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SaltTheme.colors.highlight.copy(alpha = 0.12f))
                                    .clickable {
                                        val next = selectedFolders.filterNot { it == uriStr }
                                        if (isExcludeMode) onUpdateLocalExcludedFolders(next)
                                        else onUpdateLocalIncludedFolders(next)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckBox,
                                    contentDescription = null,
                                    tint = SaltTheme.colors.highlight,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "📁 $label（点击移除）",
                                    fontSize = 12.sp,
                                    color = SaltTheme.colors.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // Discovered MediaStore audio folders
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(SaltTheme.colors.background)
                        .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(8.dp))
                ) {
                    if (discoveredFolders.isEmpty()) {
                        item {
                            Text(
                                text = "暂未发现包含音频的本地文件夹，请点击下方通过系统选择器添加目录",
                                color = SaltTheme.colors.subText,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else {
                        items(discoveredFolders, key = { it.path }) { folder ->
                            val checked = selectedFolders.any { it.equals(folder.path, ignoreCase = true) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val next = if (checked) {
                                            selectedFolders.filterNot { it.equals(folder.path, ignoreCase = true) }
                                        } else {
                                            if (!isExcludeMode && preferences.localScanMode == LocalScanMode.ALL) {
                                                onSelectLocalScanMode(LocalScanMode.INCLUDE_ONLY)
                                            }
                                            selectedFolders + folder.path
                                        }
                                        if (isExcludeMode) onUpdateLocalExcludedFolders(next)
                                        else onUpdateLocalIncludedFolders(next)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (checked) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = folder.displayName,
                                        fontSize = 13.sp,
                                        fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${folder.trackCount} 个音频文件",
                                        color = SaltTheme.colors.subText,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            ItemDivider(startIndent = 40.dp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { safFolderLauncher.launch(null) },
                        text = "系统选择自定义目录",
                        type = ButtonType.Sub,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            showLocalFolderSheet = false
                            onRescanLocal()
                        },
                        text = "完成并扫描",
                        type = ButtonType.Highlight,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
