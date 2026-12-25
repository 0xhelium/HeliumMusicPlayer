package com.helium.musicplayer.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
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
    onSave: (ServerConfig) -> Unit,
    onDelete: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    var sourceType by remember(existingServer) {
        mutableStateOf(
            existingServer?.type?.takeIf { it != SourceType.GOOGLE_DRIVE && it != SourceType.LOCAL }
                ?: SourceType.NAVIDROME
        )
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

    var isTesting by remember { mutableStateOf(false) }
    var testResultSuccess by remember { mutableStateOf<Boolean?>(null) }
    var testMessage by remember { mutableStateOf<String?>(null) }

    fun buildConfig(): ServerConfig {
        val wifiFormat = if (wifiBitRateKbps > 0) "mp3" else "raw"
        val cellularFormat = if (cellularBitRateKbps > 0) "opus" else "raw"
        return ServerConfig(
            id = existingServer?.id ?: "${sourceType.name.lowercase()}_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { sourceType.displayLabel },
            type = sourceType,
            baseUrl = SubsonicAuth.normalizeBaseUrl(baseUrl),
            localBaseUrl = SubsonicAuth.normalizeBaseUrl(localBaseUrl),
            username = username.trim(),
            password = password,
            maxBitRateKbps = wifiBitRateKbps,
            preferredFormat = wifiFormat,
            cellularMaxBitRateKbps = cellularBitRateKbps,
            cellularFormat = cellularFormat,
            enabled = enabled,
            useLegacyAuth = useLegacyAuth
        )
    }

    val isFormValid = when (sourceType) {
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
                    SourceType.WEBDAV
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
