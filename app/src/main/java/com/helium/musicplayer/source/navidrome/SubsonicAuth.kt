package com.helium.musicplayer.source.navidrome

import com.helium.musicplayer.core.model.ServerConfig
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.MessageDigest
import java.security.SecureRandom

object SubsonicAuth {
    const val API_VERSION = "1.16.1"
    const val CLIENT_NAME = "HeliumMusicPlayer"

    private val secureRandom = SecureRandom()
    private val saltChars = "abcdefghijklmnopqrstuvwxyz0123456789"

    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        val withScheme = if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return withScheme.removeSuffix("/rest")
    }

    fun generateSalt(length: Int = 12): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(saltChars[secureRandom.nextInt(saltChars.length)])
        }
        return sb.toString()
    }

    fun stableSaltForCache(seed: String): String = md5Hex("helium-cover-$seed").take(12)

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun legacyEncodedPassword(password: String): String {
        val hex = password.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
        return "enc:$hex"
    }

    fun buildEndpointUrl(
        config: ServerConfig,
        endpoint: String,
        params: Map<String, String> = emptyMap(),
        saltOverride: String? = null
    ): HttpUrl {
        val base = normalizeBaseUrl(config.baseUrl)
        val parsed = "$base/rest/$endpoint.view".toHttpUrlOrNull()
            ?: throw IllegalArgumentException("无效的服务器地址: ${config.baseUrl}")

        val builder = parsed.newBuilder()
            .addQueryParameter("u", config.username)
            .addQueryParameter("v", API_VERSION)
            .addQueryParameter("c", CLIENT_NAME)
            .addQueryParameter("f", "json")

        if (config.useLegacyAuth) {
            builder.addQueryParameter("p", legacyEncodedPassword(config.password))
        } else {
            val salt = saltOverride ?: generateSalt()
            val token = md5Hex(config.password + salt)
            builder.addQueryParameter("t", token)
            builder.addQueryParameter("s", salt)
        }

        params.forEach { (k, v) ->
            builder.addQueryParameter(k, v)
        }
        return builder.build()
    }
}
