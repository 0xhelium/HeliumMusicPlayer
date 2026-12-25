package com.helium.musicplayer.source

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import java.util.concurrent.ConcurrentHashMap

/**
 * Stores per-origin authorization headers (e.g. WebDAV Basic Auth) so ExoPlayer, Coil,
 * and download requests authenticate transparently without leaking credentials to other origins.
 */
class RemoteAuthHeaderStore {
    private data class ScopeKey(
        val scheme: String,
        val host: String,
        val port: Int,
        val basePath: String // "" for root, or "/dav" without trailing slash
    ) {
        fun matches(url: HttpUrl): Boolean {
            if (!url.scheme.equals(scheme, ignoreCase = true)) return false
            if (!url.host.equals(host, ignoreCase = true)) return false
            if (url.port != port) return false
            if (basePath.isEmpty()) return true
            val reqPath = url.encodedPath.trimEnd('/')
            return reqPath == basePath || reqPath.startsWith("$basePath/")
        }
    }

    private val hostHeaders = ConcurrentHashMap<ScopeKey, String>()
    private val dynamicProviders = ConcurrentHashMap<ScopeKey, () -> String?>()

    fun registerBasicAuth(baseUrl: String, username: String, password: String) {
        val key = parseScopeKey(baseUrl) ?: return
        if (username.isNotBlank()) {
            hostHeaders[key] = Credentials.basic(username, password)
        }
    }

    fun registerBearerOrHeader(baseUrl: String, authHeaderValue: String) {
        val key = parseScopeKey(baseUrl) ?: return
        if (authHeaderValue.isNotBlank()) {
            hostHeaders[key] = authHeaderValue
        }
    }

    fun registerDynamicHeader(urlPrefix: String, provider: () -> String?) {
        val key = parseScopeKey(urlPrefix) ?: return
        dynamicProviders[key] = provider
    }

    fun clear() {
        hostHeaders.clear()
        dynamicProviders.clear()
    }

    fun findHeaderForUrl(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        return findHeaderForUrl(parsed)
    }

    fun findHeaderForUrl(parsed: HttpUrl): String? {
        dynamicProviders.entries
            .filter { (scope, _) -> scope.matches(parsed) }
            .maxByOrNull { (scope, _) -> scope.basePath.length }
            ?.value?.invoke()?.takeIf { it.isNotBlank() }?.let { return it }

        return hostHeaders.entries
            .filter { (scope, _) -> scope.matches(parsed) }
            .maxByOrNull { (scope, _) -> scope.basePath.length }
            ?.value
    }

    fun createInterceptor(): Interceptor = Interceptor { chain ->
        val req = chain.request()
        if (req.header("Authorization") != null) {
            return@Interceptor chain.proceed(req)
        }
        val auth = findHeaderForUrl(req.url)
        val updated = if (auth != null) {
            req.newBuilder().header("Authorization", auth).build()
        } else {
            req
        }
        chain.proceed(updated)
    }

    private fun parseScopeKey(rawUrl: String): ScopeKey? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        val normalizedPath = parsed.encodedPath.trimEnd('/').let { if (it == "/") "" else it }
        return ScopeKey(
            scheme = parsed.scheme.lowercase(),
            host = parsed.host.lowercase(),
            port = parsed.port,
            basePath = normalizedPath
        )
    }
}
