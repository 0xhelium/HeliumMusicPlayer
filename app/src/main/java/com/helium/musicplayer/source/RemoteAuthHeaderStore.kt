package com.helium.musicplayer.source

import okhttp3.Credentials
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores per-host authorization headers (e.g. WebDAV Basic Auth) so ExoPlayer, Coil,
 * and download requests authenticate transparently without leaking credentials in URLs.
 */
class RemoteAuthHeaderStore {
    private val hostHeaders = ConcurrentHashMap<String, String>()
    private val dynamicProviders = ConcurrentHashMap<String, () -> String?>()

    fun registerBasicAuth(baseUrl: String, username: String, password: String) {
        val normalized = normalizeOriginPrefix(baseUrl)
        if (normalized.isNotEmpty() && username.isNotBlank()) {
            hostHeaders[normalized] = Credentials.basic(username, password)
        }
    }

    fun registerBearerOrHeader(baseUrl: String, authHeaderValue: String) {
        val normalized = normalizeOriginPrefix(baseUrl)
        if (normalized.isNotEmpty() && authHeaderValue.isNotBlank()) {
            hostHeaders[normalized] = authHeaderValue
        }
    }

    fun registerDynamicHeader(urlPrefix: String, provider: () -> String?) {
        val normalized = normalizeOriginPrefix(urlPrefix)
        if (normalized.isNotEmpty()) {
            dynamicProviders[normalized] = provider
        }
    }

    fun clear() {
        hostHeaders.clear()
        dynamicProviders.clear()
    }

    fun findHeaderForUrl(url: String): String? {
        dynamicProviders.entries.firstOrNull { (prefix, _) ->
            url.startsWith(prefix, ignoreCase = true)
        }?.value?.invoke()?.takeIf { it.isNotBlank() }?.let { return it }

        return hostHeaders.entries.firstOrNull { (prefix, _) ->
            url.startsWith(prefix, ignoreCase = true)
        }?.value
    }

    fun createInterceptor(): Interceptor = Interceptor { chain ->
        val req = chain.request()
        if (req.header("Authorization") != null) {
            return@Interceptor chain.proceed(req)
        }
        val auth = findHeaderForUrl(req.url.toString())
        val updated = if (auth != null) {
            req.newBuilder().header("Authorization", auth).build()
        } else {
            req
        }
        chain.proceed(updated)
    }

    private fun normalizeOriginPrefix(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }
}
