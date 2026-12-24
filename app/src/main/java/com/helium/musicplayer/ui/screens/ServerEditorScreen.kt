package com.helium.musicplayer.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.source.googledrive.GoogleDriveFolderItem
import com.helium.musicplayer.source.googledrive.GoogleDriveOAuthHelper
import com.helium.musicplayer.source.navidrome.SubsonicAuth
import com.helium.musicplayer.ui.components.FilterPill
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonType
import com.moriafly.salt.ui.ItemDivider
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.ItemEditPassword
import com.moriafly.salt.ui.ItemInfo
import com.moriafly.salt.ui.ItemInfoType
import com.moriafly.salt.ui.ItemOuterTitle
import com.moriafly.salt.ui.ItemSwitcher
import com.moriafly.salt.ui.RoundedColumn
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.TitleBar
import com.moriafly.salt.ui.UnstableSaltUiApi
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(UnstableSaltUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun ServerEditorScreen(
    existingServer: ServerConfig?,
    onBack: () -> Unit,
    onTestConnection: suspend (ServerConfig) -> Result<String>,
    onExchangeGoogleAuthCode: suspend (clientId: String, clientSecret: String, authCode: String) -> Result<com.helium.musicplayer.source.googledrive.GoogleDriveTokenBundle> = { _, _, _ ->
        Result.failure(IllegalStateException("OAuth handler not wired"))
    },
    onListGoogleDriveFolders: suspend (clientId: String, clientSecret: String, refreshToken: String, parentId: String) -> Result<List<GoogleDriveFolderItem>> = { _, _, _, _ ->
        Result.failure(IllegalStateException("Folder browser not wired"))
    },
    onSave: (ServerConfig) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val oauthRedirect by GoogleDriveOAuthHelper.redirectResult.collectAsStateWithLifecycle()

    var sourceType by remember(existingServer) {
        mutableStateOf(existingServer?.type ?: SourceType.NAVIDROME)
    }
    var name by remember(existingServer) {
        mutableStateOf(existingServer?.name ?: "我的 Navidrome")
    }
    var baseUrl by remember(existingServer) { mutableStateOf(existingServer?.baseUrl ?: "") }
    var localBaseUrl by remember(existingServer) { mutableStateOf(existingServer?.localBaseUrl ?: "") }
    var username by remember(existingServer) { mutableStateOf(existingServer?.username ?: "") }
    var password by remember(existingServer) { mutableStateOf(existingServer?.password ?: "") }
    var wifiBitRateKbps by remember(existingServer) { mutableIntStateOf(existingServer?.maxBitRateKbps ?: 0) }
    var cellularBitRateKbps by remember(existingServer) {
        mutableIntStateOf(existingServer?.cellularMaxBitRateKbps ?: 192)
    }
    var enabled by remember(existingServer) { mutableStateOf(existingServer?.enabled ?: true) }
    var useLegacyAuth by remember(existingServer) { mutableStateOf(existingServer?.useLegacyAuth ?: false) }

    // Google Drive dual-mode fields (0 = OAuth Browser PKCE, 1 = Direct Refresh Token / rclone)
    var driveAuthMode by remember(existingServer) {
        mutableIntStateOf(if (!existingServer?.googleRefreshToken.isNullOrBlank()) 1 else 0)
    }
    var googleClientId by remember(existingServer) { mutableStateOf(existingServer?.googleClientId ?: "") }
    var googleClientSecret by remember(existingServer) { mutableStateOf(existingServer?.googleClientSecret ?: "") }
    var googleRefreshToken by remember(existingServer) { mutableStateOf(existingServer?.googleRefreshToken ?: "") }
    var googleFolderId by remember(existingServer) { mutableStateOf(existingServer?.googleDriveFolderId ?: "") }
    var googleFolderName by remember(existingServer) { mutableStateOf(existingServer?.googleDriveFolderName ?: "") }
    var driveFolders by remember { mutableStateOf<List<GoogleDriveFolderItem>>(emptyList()) }
    var isLoadingFolders by remember { mutableStateOf(false) }

    var isTesting by remember { mutableStateOf(false) }
    var testResultSuccess by remember { mutableStateOf<Boolean?>(null) }
    var testMessage by remember { mutableStateOf<String?>(null) }

    // Automatically exchange Google OAuth redirect code when returning from system browser
    LaunchedEffect(oauthRedirect) {
        val redirect = oauthRedirect ?: return@LaunchedEffect
        if (sourceType != SourceType.GOOGLE_DRIVE) return@LaunchedEffect
        GoogleDriveOAuthHelper.consumeRedirectResult()
        if (!redirect.error.isNullOrBlank()) {
            testResultSuccess = false
            testMessage = "Google 授权取消或失败：${redirect.error}"
            return@LaunchedEffect
        }
        val code = redirect.code ?: return@LaunchedEffect
        isTesting = true
        testMessage = "正在换取 Google Drive 访问令牌..."
        val res = onExchangeGoogleAuthCode(googleClientId, googleClientSecret, code)
        isTesting = false
        res.onSuccess { bundle ->
            if (!bundle.refreshToken.isNullOrBlank()) {
                googleRefreshToken = bundle.refreshToken
            }
            if (!bundle.accountEmail.isNullOrBlank()) {
                username = bundle.accountEmail
            }
            testResultSuccess = true
            testMessage = "Google Drive 授权成功（${bundle.accountEmail ?: "已获取 Refresh Token"}），可直接浏览目录或保存"
        }.onFailure { err ->
            testResultSuccess = false
            testMessage = err.message ?: "授权失败"
        }
    }

    fun buildConfig(): ServerConfig {
        val wifiFormat = if (wifiBitRateKbps > 0) "mp3" else "raw"
        val cellularFormat = if (cellularBitRateKbps > 0) "opus" else "raw"
        return ServerConfig(
            id = existingServer?.id ?: "${sourceType.name.lowercase()}_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { sourceType.displayLabel },
            type = sourceType,
            baseUrl = if (sourceType == SourceType.GOOGLE_DRIVE) {
                "https://www.googleapis.com/drive/v3"
            } else {
                SubsonicAuth.normalizeBaseUrl(baseUrl)
            },
            localBaseUrl = if (sourceType == SourceType.GOOGLE_DRIVE) "" else SubsonicAuth.normalizeBaseUrl(localBaseUrl),
            username = username.trim(),
            password = password,
            maxBitRateKbps = wifiBitRateKbps,
            preferredFormat = wifiFormat,
            cellularMaxBitRateKbps = cellularBitRateKbps,
            cellularFormat = cellularFormat,
            enabled = enabled,
            useLegacyAuth = useLegacyAuth,
            googleDriveFolderId = googleFolderId.trim(),
            googleDriveFolderName = googleFolderName.trim(),
            googleClientId = googleClientId.trim(),
            googleClientSecret = googleClientSecret.trim(),
            googleRefreshToken = googleRefreshToken.trim()
        )
    }

    val isFormValid = when (sourceType) {
        SourceType.GOOGLE_DRIVE -> googleClientId.isNotBlank() && googleRefreshToken.isNotBlank()
        SourceType.WEBDAV -> baseUrl.isNotBlank()
        else -> baseUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SaltTheme.colors.background)
            .verticalScroll(rememberScrollState())
    ) {
        TitleBar(
            onBack = onBack,
            text = if (existingServer == null) "添加远程音乐源" else "编辑远程音乐源"
        )

        ItemOuterTitle(text = "协议类型")
        RoundedColumn {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    SourceType.NAVIDROME,
                    SourceType.JELLYFIN,
                    SourceType.WEBDAV,
                    SourceType.GOOGLE_DRIVE
                ).forEach { type ->
                    FilterPill(
                        label = type.displayLabel,
                        selected = sourceType == type,
                        onClick = {
                            if (existingServer == null) {
                                sourceType = type
                                if (name.startsWith("我的 ") || name.isBlank()) {
                                    name = "我的 ${type.displayLabel}"
                                }
                            }
                        }
                    )
                }
            }
        }

        if (sourceType == SourceType.GOOGLE_DRIVE) {
            var showDriveGuide by remember { mutableStateOf(false) }
            var copiedHint by remember { mutableStateOf<String?>(null) }

            fun copyToClipboard(label: String, text: String) {
                val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
                copiedHint = "已复制：$label"
            }

            ItemOuterTitle(text = "配置说明（首次添加请先看这里）")
            RoundedColumn {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "新手推荐用「OAuth 浏览器登录」：只需填入你自己在 Google Cloud 免费创建的 Client ID，点一下「浏览器授权」就会自动获取令牌，无需手动找 Refresh Token。",
                        color = SaltTheme.colors.subText,
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = { showDriveGuide = true },
                        text = "查看保姆级配置教程（含一键复制参数）",
                        type = ButtonType.Sub,
                        modifier = Modifier.fillMaxWidth()
                    )
                    copiedHint?.let { hint ->
                        Text(
                            text = hint,
                            color = SaltTheme.colors.highlight,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            ItemOuterTitle(text = "Google Drive 接入模式")
            RoundedColumn {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterPill(
                        label = "浏览器登录 (推荐)",
                        selected = driveAuthMode == 0,
                        onClick = { driveAuthMode = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    FilterPill(
                        label = "Refresh Token 直连",
                        selected = driveAuthMode == 1,
                        onClick = { driveAuthMode = 1 },
                        modifier = Modifier.weight(1f)
                    )
                }
                ItemDivider()
                ItemEdit(
                    text = name,
                    onChange = { name = it },
                    hint = "显示名称（如：我的 Google Drive 曲库）"
                )
                ItemDivider()
                ItemEdit(
                    text = googleClientId,
                    onChange = { googleClientId = it },
                    hint = "1. 必填：OAuth Client ID（xxx.apps.googleusercontent.com）"
                )
                ItemDivider()
                ItemEditPassword(
                    text = googleClientSecret,
                    onChange = { googleClientSecret = it },
                    hint = if (driveAuthMode == 0) {
                        "2. Client Secret（Android 类型留空；Web/桌面类型请填写）"
                    } else {
                        "2. Client Secret（与下方 Refresh Token 对应的客户端密钥）"
                    }
                )
                if (driveAuthMode == 0) {
                    ItemDivider()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "回调地址：${GoogleDriveOAuthHelper.REDIRECT_URI}",
                                color = SaltTheme.colors.subText,
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "复制",
                                color = SaltTheme.colors.highlight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable { copyToClipboard("回调地址", GoogleDriveOAuthHelper.REDIRECT_URI) }
                                    .padding(start = 8.dp)
                            )
                        }
                        Button(
                            onClick = {
                                if (googleClientId.isBlank()) {
                                    testResultSuccess = false
                                    testMessage = "请先填写 Google OAuth Client ID（可点上方「保姆级配置教程」获取）"
                                    return@Button
                                }
                                val authUrl = GoogleDriveOAuthHelper.buildAuthorizationUrl(googleClientId)
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                                }.onFailure { err ->
                                    testResultSuccess = false
                                    testMessage = "无法打开浏览器：${err.message}"
                                }
                            },
                            text = if (googleRefreshToken.isNotBlank()) "已获取令牌 · 重新浏览器授权" else "3. 使用浏览器完成 Google 授权",
                            type = ButtonType.Highlight,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = if (googleRefreshToken.isNotBlank()) {
                                "✓ 已成功获取 Refresh Token，接下来可直接浏览文件夹或点击底部「保存音乐源」"
                            } else {
                                "说明：完成浏览器登录后会自动填入 Refresh Token，无需手动填写"
                            },
                            color = if (googleRefreshToken.isNotBlank()) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                            fontSize = 11.sp
                        )
                    }
                } else {
                    ItemDivider()
                    ItemEditPassword(
                        text = googleRefreshToken,
                        onChange = { googleRefreshToken = it },
                        hint = "3. 必填：Refresh Token（来自 OAuth Playground 或 rclone）"
                    )
                }
            }

            if (showDriveGuide) {
                GoogleDriveSetupGuideDialog(
                    onCopy = { label, value -> copyToClipboard(label, value) },
                    onOpenUrl = { url ->
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    },
                    onDismiss = { showDriveGuide = false }
                )
            }

            ItemOuterTitle(text = "云盘音乐目录（留空则扫描整个云盘）")
            RoundedColumn {
                ItemEdit(
                    text = googleFolderId,
                    onChange = { googleFolderId = it },
                    hint = "文件夹 ID（可选；授权后直接点下方「浏览文件夹」自动填入）"
                )
                ItemDivider()
                ItemEdit(
                    text = googleFolderName,
                    onChange = { googleFolderName = it },
                    hint = "目录备注名（可选，如：Music / 无损合集）"
                )
                ItemDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (!isFormValid || isLoadingFolders) return@Button
                            isLoadingFolders = true
                            scope.launch {
                                val res = onListGoogleDriveFolders(
                                    googleClientId,
                                    googleClientSecret,
                                    googleRefreshToken,
                                    googleFolderId.ifBlank { "root" }
                                )
                                isLoadingFolders = false
                                res.onSuccess { list ->
                                    driveFolders = list
                                    if (list.isEmpty()) {
                                        testResultSuccess = true
                                        testMessage = "当前目录下没有子文件夹，可直接保存并扫描"
                                    }
                                }.onFailure { err ->
                                    testResultSuccess = false
                                    testMessage = err.message ?: "读取文件夹列表失败"
                                }
                            }
                        },
                        text = if (isLoadingFolders) "正在读取云盘文件夹..." else "浏览并选择云盘文件夹",
                        enabled = isFormValid && !isLoadingFolders,
                        type = ButtonType.Sub,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (driveFolders.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            driveFolders.forEach { folder ->
                                Text(
                                    text = "📁 ${folder.name}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = SaltTheme.colors.text,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(SaltTheme.colors.background)
                                        .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(6.dp))
                                        .clickable {
                                            googleFolderId = folder.id
                                            googleFolderName = folder.name
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else {
            ItemOuterTitle(text = "服务器地址与认证")
            RoundedColumn {
                ItemEdit(
                    text = name,
                    onChange = { name = it },
                    hint = "显示名称（如：家庭 NAS / ${sourceType.displayLabel}）"
                )
                ItemDivider()
                ItemEdit(
                    text = baseUrl,
                    onChange = { baseUrl = it },
                    hint = when (sourceType) {
                        SourceType.WEBDAV -> "主地址（如：https://alist.example.com/dav/music）"
                        else -> "主地址 / 公网地址（如：https://music.example.com）"
                    }
                )
                ItemDivider()
                ItemEdit(
                    text = localBaseUrl,
                    onChange = { localBaseUrl = it },
                    hint = "可选局域网地址（如：http://192.168.1.10:4533，连 Wi-Fi 自动优先）"
                )
                ItemDivider()
                ItemEdit(
                    text = username,
                    onChange = { username = it },
                    hint = if (sourceType == SourceType.WEBDAV) "用户名（匿名 WebDAV 可留空）" else "用户名"
                )
                ItemDivider()
                ItemEditPassword(
                    text = password,
                    onChange = { password = it },
                    hint = "密码"
                )
            }

            if (sourceType != SourceType.WEBDAV) {
                ItemOuterTitle(text = "分网络流媒体音质策略")
                RoundedColumn {
                    val wifiOptions = listOf(0 to "原音质", 320 to "320k", 192 to "192k", 128 to "128k")
                    val cellOptions = listOf(0 to "原音质", 256 to "256k", 192 to "192k", 128 to "128k")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Wi-Fi 环境下音质（推荐原音质 FLAC/RAW）",
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            wifiOptions.forEach { (rate, label) ->
                                FilterPill(
                                    label = label,
                                    selected = wifiBitRateKbps == rate,
                                    onClick = { wifiBitRateKbps = rate },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Text(
                            text = "移动网络（4G/5G）下音质（自动 Opus 转码省流量）",
                            color = SaltTheme.colors.subText,
                            style = SaltTheme.textStyles.sub
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            cellOptions.forEach { (rate, label) ->
                                FilterPill(
                                    label = label,
                                    selected = cellularBitRateKbps == rate,
                                    onClick = { cellularBitRateKbps = rate },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        ItemOuterTitle(text = "高级选项")
        RoundedColumn {
            ItemSwitcher(
                state = enabled,
                onChange = { enabled = it },
                text = "启用此音乐源",
                sub = "停用后曲库与搜索中将暂时隐藏此来源"
            )
            if (sourceType == SourceType.NAVIDROME) {
                ItemDivider()
                ItemSwitcher(
                    state = useLegacyAuth,
                    onChange = { useLegacyAuth = it },
                    text = "兼容模式（旧版认证）",
                    sub = "默认使用安全 MD5 Token + Salt；仅当旧服务器不兼容时开启"
                )
            }
        }

        if (testMessage != null) {
            RoundedColumn {
                ItemInfo(
                    text = testMessage.orEmpty(),
                    infoType = if (testResultSuccess == true) {
                        ItemInfoType.Success
                    } else {
                        ItemInfoType.Warning
                    }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    if (!isFormValid || isTesting) return@Button
                    isTesting = true
                    testMessage = "正在测试连接..."
                    testResultSuccess = null
                    scope.launch {
                        val res = onTestConnection(buildConfig())
                        isTesting = false
                        res.onSuccess { msg ->
                            testResultSuccess = true
                            testMessage = msg
                        }.onFailure { err ->
                            testResultSuccess = false
                            testMessage = "连接失败：${err.message ?: "请检查配置与网络"}"
                        }
                    }
                },
                text = if (isTesting) "测试中..." else "测试连接",
                enabled = isFormValid && !isTesting,
                type = ButtonType.Sub,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                onClick = {
                    if (!isFormValid) return@Button
                    onSave(buildConfig())
                    onBack()
                },
                text = "保存音乐源",
                enabled = isFormValid,
                type = ButtonType.Highlight,
                modifier = Modifier.fillMaxWidth()
            )

            if (existingServer != null && onDelete != null) {
                Button(
                    onClick = {
                        onDelete(existingServer.id)
                        onBack()
                    },
                    text = "删除此音乐源",
                    type = ButtonType.Sub,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun GoogleDriveSetupGuideDialog(
    onCopy: (label: String, value: String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = 浏览器登录(推荐), 1 = Refresh Token(Playground/rclone)
    val cardShape = RoundedCornerShape(6.dp)

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SaltTheme.colors.subBackground,
        shape = RoundedCornerShape(8.dp),
        title = {
            Text(
                text = "Google Drive 接入配置教程",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "说明：Google 要求个人开源播放器通过你自己的免费 Google Cloud 凭证读取云盘，整个过程完全免费且仅对你自己可见。",
                    color = SaltTheme.colors.subText,
                    fontSize = 11.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterPill(
                        label = "方式一：浏览器登录",
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f)
                    )
                    FilterPill(
                        label = "方式二：直连 Token",
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Shared Step 1 & Step 2
                GuideStepCard(
                    step = "第 1 步 · 开启 Google Drive API（约 30 秒）",
                    body = "打开 Google Cloud Console → 顶部新建或任选一个项目 → 搜索「Google Drive API」并点击【启用 (Enable)】。",
                    actionLabel = "打开 Google Cloud Console",
                    onAction = { onOpenUrl("https://console.cloud.google.com/apis/library/drive.googleapis.com") }
                )

                GuideStepCard(
                    step = "第 2 步 · 把自己加入测试用户",
                    body = "左侧菜单进入「API 和服务 → OAuth 同意屏幕」→ 选择【外部 (External)】→ 应用名称随便填（如 Helium）→ 在「测试用户 (Test users)」中点击添加你自己的 Gmail 邮箱并保存。",
                    actionLabel = "打开 OAuth 同意屏幕",
                    onAction = { onOpenUrl("https://console.cloud.google.com/apis/credentials/consent") }
                )

                if (selectedTab == 0) {
                    GuideStepCard(
                        step = "第 3 步 · 创建 OAuth 客户端 ID（选桌面应用或 Web）",
                        body = "进入「API 和服务 → 凭据 → + 创建凭据 → OAuth 客户端 ID」：\n• 如果选【Android】类型：填写包名 com.helium.musicplayer，无需 Client Secret。\n• 如果选【Web 应用】或【桌面应用】：同时记下 Client ID 和 Client Secret，并在「已获授权的重定向 URI」里添加下方回调地址：",
                        copyLabel = "复制回调地址",
                        copyValue = GoogleDriveOAuthHelper.REDIRECT_URI,
                        onCopy = { onCopy("回调地址", GoogleDriveOAuthHelper.REDIRECT_URI) },
                        actionLabel = "打开凭据页面",
                        onAction = { onOpenUrl("https://console.cloud.google.com/apis/credentials") }
                    )
                    GuideStepCard(
                        step = "第 4 步 · 回到本页点击浏览器授权",
                        body = "把复制好的 Client ID（以 .apps.googleusercontent.com 结尾）粘回上一页 → 点击「使用浏览器完成 Google 授权」→ 在浏览器登录你的 Google 账号并允许只读权限 → 自动跳回 App 后即完成！不需要自己找 Refresh Token。"
                    )
                } else {
                    GuideStepCard(
                        step = "第 3 步 · 获取 Client ID、Secret 与 Refresh Token",
                        body = "1) 如果电脑上已经用过 rclone 挂载 Google Drive：直接打开 rclone.conf，把 client_id、client_secret 和 token 里的 refresh_token 粘贴过来即可。\n2) 没有 rclone 的话，可在 Google Cloud 创建【Web 应用】客户端，重定向 URI 填 https://developers.google.com/oauthplayground，然后打开下方 Playground：",
                        copyLabel = "复制 Drive 只读权限 Scope",
                        copyValue = "https://www.googleapis.com/auth/drive.readonly",
                        onCopy = { onCopy("Drive Scope", "https://www.googleapis.com/auth/drive.readonly") },
                        actionLabel = "打开 OAuth Playground",
                        onAction = { onOpenUrl("https://developers.google.com/oauthplayground/") }
                    )
                    GuideStepCard(
                        step = "第 4 步 · 在 Playground 换取 Refresh Token",
                        body = "点 Playground 右上角齿轮 ⚙ → 勾选「Use your own OAuth credentials」并填入 Client ID & Secret → 左侧输入框粘贴刚刚复制的只读 Scope → 点【Authorize APIs】登录授权 → 第 2 步点【Exchange authorization code for tokens】→ 复制生成的 Refresh token 粘回本页！"
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(SaltTheme.colors.background)
                        .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "关于「目标文件夹 ID」",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "可以完全留空！授权完成后点击「浏览并选择云盘文件夹」，直接点选你的音乐目录就会自动填入 ID。如果你想手动填，打开电脑网页版云盘进入该文件夹，网址 drive.google.com/drive/folders/ 后面的那一串字母数字就是文件夹 ID。",
                        color = SaltTheme.colors.subText,
                        fontSize = 11.sp
                    )
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text("我知道了", color = SaltTheme.colors.highlight, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

@Composable
private fun GuideStepCard(
    step: String,
    body: String,
    copyLabel: String? = null,
    copyValue: String? = null,
    onCopy: (() -> Unit)? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val cardShape = RoundedCornerShape(6.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(SaltTheme.colors.background)
            .border(Dp.Hairline, SaltTheme.colors.stroke, cardShape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = step,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = SaltTheme.colors.highlight
        )
        Text(
            text = body,
            color = SaltTheme.colors.text,
            fontSize = 11.sp
        )
        if (!copyValue.isNullOrBlank()) {
            Text(
                text = copyValue,
                color = SaltTheme.colors.subText,
                fontSize = 10.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(SaltTheme.colors.subBackground)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            )
        }
        if (onCopy != null || onAction != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (onCopy != null && copyLabel != null) {
                    Text(
                        text = copyLabel,
                        color = SaltTheme.colors.highlight,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(SaltTheme.colors.highlight.copy(alpha = 0.14f))
                            .clickable(onClick = onCopy)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
                if (onAction != null && actionLabel != null) {
                    Text(
                        text = actionLabel,
                        color = SaltTheme.colors.text,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(SaltTheme.colors.subBackground)
                            .border(Dp.Hairline, SaltTheme.colors.stroke, RoundedCornerShape(4.dp))
                            .clickable(onClick = onAction)
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

