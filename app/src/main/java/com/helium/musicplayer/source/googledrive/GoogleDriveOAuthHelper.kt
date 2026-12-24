package com.helium.musicplayer.source.googledrive

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

data class GoogleDriveOAuthRedirect(
    val code: String? = null,
    val error: String? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

data class GoogleDriveTokenBundle(
    val accessToken: String,
    val refreshToken: String?,
    val expiresInSec: Long,
    val accountEmail: String? = null
)

data class GoogleDriveFolderItem(
    val id: String,
    val name: String
)

@Serializable
private data class OAuthTokenResponseDto(
    @SerialName("access_token") val accessToken: String? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("expires_in") val expiresIn: Long = 3600L,
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null
)

@Serializable
private data class DriveAboutResponseDto(
    val user: DriveAboutUserDto? = null
)

@Serializable
private data class DriveAboutUserDto(
    val displayName: String? = null,
    val emailAddress: String? = null
)

@Serializable
private data class DriveFolderListDto(
    val files: List<DriveFolderDto> = emptyList()
)

@Serializable
private data class DriveFolderDto(
    val id: String = "",
    val name: String = ""
)

/**
 * Handles Google Drive OAuth 2.0 PKCE browser authorization as well as direct Refresh Token
 * exchange and folder browsing (no Google Play Services dependency).
 */
object GoogleDriveOAuthHelper {
    const val REDIRECT_URI = "com.helium.musicplayer:/oauth2redirect"
    const val DRIVE_READONLY_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    const val DRIVE_API_BASE = "https://www.googleapis.com/drive/v3"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    private var pendingCodeVerifier: String? = null

    private val _redirectResult = MutableStateFlow<GoogleDriveOAuthRedirect?>(null)
    val redirectResult: StateFlow<GoogleDriveOAuthRedirect?> = _redirectResult.asStateFlow()

    fun buildAuthorizationUrl(clientId: String): String {
        val verifier = generateCodeVerifier()
        pendingCodeVerifier = verifier
        val challenge = generateCodeChallenge(verifier)
        return AUTH_ENDPOINT.toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("client_id", clientId.trim())
            .addQueryParameter("redirect_uri", REDIRECT_URI)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("scope", DRIVE_READONLY_SCOPE)
            .addQueryParameter("access_type", "offline")
            .addQueryParameter("prompt", "consent")
            .addQueryParameter("code_challenge", challenge)
            .addQueryParameter("code_challenge_method", "S256")
            .build()
            .toString()
    }

    fun onRedirectUri(uri: Uri?) {
        if (uri == null) return
        if (uri.scheme != "com.helium.musicplayer") return
        val code = uri.getQueryParameter("code")
        val error = uri.getQueryParameter("error")
        if (!code.isNullOrBlank() || !error.isNullOrBlank()) {
            _redirectResult.value = GoogleDriveOAuthRedirect(code = code, error = error)
        }
    }

    fun consumeRedirectResult() {
        _redirectResult.value = null
    }

    suspend fun exchangeAuthCodeForTokens(
        httpClient: OkHttpClient,
        clientId: String,
        clientSecret: String,
        authCode: String,
        tokenEndpoint: String = TOKEN_ENDPOINT,
        driveApiBase: String = DRIVE_API_BASE
    ): Result<GoogleDriveTokenBundle> = withContext(Dispatchers.IO) {
        runCatching {
            val formBuilder = FormBody.Builder()
                .add("client_id", clientId.trim())
                .add("code", authCode.trim())
                .add("grant_type", "authorization_code")
                .add("redirect_uri", REDIRECT_URI)
            if (clientSecret.isNotBlank()) {
                formBuilder.add("client_secret", clientSecret.trim())
            }
            pendingCodeVerifier?.let { verifier ->
                formBuilder.add("code_verifier", verifier)
            }

            val req = Request.Builder()
                .url(tokenEndpoint)
                .post(formBuilder.build())
                .build()
            val bodyStr = httpClient.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDto = runCatching { json.decodeFromString(OAuthTokenResponseDto.serializer(), text) }.getOrNull()
                    val detail = errDto?.errorDescription ?: errDto?.error ?: "HTTP ${resp.code}"
                    error("OAuth 换取 Token 失败：$detail")
                }
                text
            }
            val dto = json.decodeFromString(OAuthTokenResponseDto.serializer(), bodyStr)
            val accessToken = dto.accessToken?.takeIf { it.isNotBlank() }
                ?: error("未返回有效的 access_token")
            val email = fetchUserEmail(httpClient, accessToken, driveApiBase)
            GoogleDriveTokenBundle(
                accessToken = accessToken,
                refreshToken = dto.refreshToken?.takeIf { it.isNotBlank() },
                expiresInSec = dto.expiresIn,
                accountEmail = email
            )
        }
    }

    suspend fun refreshAccessToken(
        httpClient: OkHttpClient,
        clientId: String,
        clientSecret: String,
        refreshToken: String,
        tokenEndpoint: String = TOKEN_ENDPOINT
    ): Result<GoogleDriveTokenBundle> = withContext(Dispatchers.IO) {
        runCatching {
            refreshAccessTokenBlocking(
                httpClient = httpClient,
                clientId = clientId,
                clientSecret = clientSecret,
                refreshToken = refreshToken,
                tokenEndpoint = tokenEndpoint
            )
        }
    }

    internal fun refreshAccessTokenBlocking(
        httpClient: OkHttpClient,
        clientId: String,
        clientSecret: String,
        refreshToken: String,
        tokenEndpoint: String = TOKEN_ENDPOINT
    ): GoogleDriveTokenBundle {
        require(clientId.isNotBlank()) { "请先填写 Google OAuth Client ID" }
        require(refreshToken.isNotBlank()) { "请先完成 Google 授权或填写 Refresh Token" }
        val formBuilder = FormBody.Builder()
            .add("client_id", clientId.trim())
            .add("refresh_token", refreshToken.trim())
            .add("grant_type", "refresh_token")
        if (clientSecret.isNotBlank()) {
            formBuilder.add("client_secret", clientSecret.trim())
        }
        val req = Request.Builder()
            .url(tokenEndpoint)
            .post(formBuilder.build())
            .build()
        val bodyStr = httpClient.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val errDto = runCatching { json.decodeFromString(OAuthTokenResponseDto.serializer(), text) }.getOrNull()
                val detail = errDto?.errorDescription ?: errDto?.error ?: "HTTP ${resp.code}"
                error("Google Drive Token 刷新失败：$detail")
            }
            text
        }
        val dto = json.decodeFromString(OAuthTokenResponseDto.serializer(), bodyStr)
        val accessToken = dto.accessToken?.takeIf { it.isNotBlank() }
            ?: error("刷新 Token 未返回 access_token")
        return GoogleDriveTokenBundle(
            accessToken = accessToken,
            refreshToken = dto.refreshToken ?: refreshToken,
            expiresInSec = dto.expiresIn
        )
    }

    suspend fun listSubFolders(
        httpClient: OkHttpClient,
        accessToken: String,
        parentFolderId: String = "root",
        driveApiBase: String = DRIVE_API_BASE
    ): Result<List<GoogleDriveFolderItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val safeParent = parentFolderId.trim().ifBlank { "root" }.replace("'", "")
            val q = "'$safeParent' in parents and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
            val url = "$driveApiBase/files".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("q", q)
                .addQueryParameter("fields", "files(id,name)")
                .addQueryParameter("orderBy", "name")
                .addQueryParameter("pageSize", "100")
                .addQueryParameter("supportsAllDrives", "true")
                .addQueryParameter("includeItemsFromAllDrives", "true")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .build()
            val bodyStr = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("获取云盘文件夹失败：HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            val dto = json.decodeFromString(DriveFolderListDto.serializer(), bodyStr)
            dto.files.filter { it.id.isNotBlank() }.map { GoogleDriveFolderItem(it.id, it.name) }
        }
    }

    internal fun fetchUserEmail(
        httpClient: OkHttpClient,
        accessToken: String,
        driveApiBase: String = DRIVE_API_BASE
    ): String? {
        val url = "$driveApiBase/about?fields=user(displayName,emailAddress)"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val dto = json.decodeFromString(DriveAboutResponseDto.serializer(), resp.body?.string().orEmpty())
                dto.user?.emailAddress?.takeIf { it.isNotBlank() } ?: dto.user?.displayName
            }
        }.getOrNull()
    }

    private fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun generateCodeChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }
}
