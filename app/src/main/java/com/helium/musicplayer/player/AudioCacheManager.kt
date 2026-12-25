package com.helium.musicplayer.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import coil.Coil
import coil.request.ImageRequest
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.Collections
import java.util.TreeSet

@OptIn(UnstableApi::class)
internal class DynamicLruCacheEvictor(initialMaxBytes: Long) : CacheEvictor {

    @Volatile
    var maxBytes: Long = initialMaxBytes
        private set

    private val leastRecentlyUsed: TreeSet<CacheSpan> = TreeSet { lhs, rhs ->
        val d = lhs.lastTouchTimestamp - rhs.lastTouchTimestamp
        if (d == 0L) lhs.compareTo(rhs) else if (d < 0L) -1 else 1
    }

    private var currentSize: Long = 0L

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() = Unit

    @Synchronized
    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        if (length != C.LENGTH_UNSET.toLong()) {
            evictCache(cache, length)
        }
    }

    @Synchronized
    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        leastRecentlyUsed.add(span)
        currentSize += span.length
        evictCache(cache, 0L)
    }

    @Synchronized
    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        if (leastRecentlyUsed.remove(span)) {
            currentSize -= span.length
        }
    }

    @Synchronized
    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        onSpanRemoved(cache, oldSpan)
        onSpanAdded(cache, newSpan)
    }

    @Synchronized
    fun updateMaxBytes(newMaxBytes: Long, cache: Cache?) {
        maxBytes = newMaxBytes.coerceAtLeast(128L * 1024L * 1024L)
        if (cache != null) {
            evictCache(cache, 0L)
        }
    }

    private fun evictCache(cache: Cache, requiredSpace: Long) {
        val limit = maxBytes
        while (currentSize + requiredSpace > limit && leastRecentlyUsed.isNotEmpty()) {
            val oldest = leastRecentlyUsed.first()
            cache.removeSpan(oldest)
        }
    }
}

@OptIn(UnstableApi::class)
class AudioCacheManager(
    private val context: Context,
    maxCacheMb: Int = 1024
) {
    companion object {
        private const val PREFS_NAME = "helium_audio_cache_prefs"
        private const val KEY_LIMIT_MB = "stream_cache_limit_mb"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val cacheDir: File = File(context.cacheDir, "media_stream_cache").apply { mkdirs() }
    private val dbProvider = StandaloneDatabaseProvider(context.applicationContext)
    private val inFlightPrefetches = Collections.synchronizedSet(HashSet<String>())

    @Volatile
    private var cache: SimpleCache? = null

    @Volatile
    private var currentLimitBytes: Long =
        prefs.getInt(KEY_LIMIT_MB, maxCacheMb).coerceAtLeast(128).toLong() * 1024L * 1024L

    private val evictor = DynamicLruCacheEvictor(currentLimitBytes)

    fun getCurrentLimitMb(): Int = (currentLimitBytes / (1024L * 1024L)).toInt()

    @Synchronized
    fun updateCacheLimitMb(limitMb: Int) {
        val clampedMb = limitMb.coerceAtLeast(128)
        val newBytes = clampedMb.toLong() * 1024L * 1024L
        currentLimitBytes = newBytes
        prefs.edit().putInt(KEY_LIMIT_MB, clampedMb).apply()
        evictor.updateMaxBytes(newBytes, cache)
    }

    @Synchronized
    fun getOrCreateCache(): SimpleCache {
        cache?.let { return it }
        evictor.updateMaxBytes(currentLimitBytes, null)
        return SimpleCache(cacheDir, evictor, dbProvider).also { cache = it }
    }

    fun isTrackCached(trackId: String): Boolean {
        val active = cache ?: getOrCreateCache()
        return runCatching {
            active.getCachedBytes(trackId, 0L, 128L * 1024L) >= 64L * 1024L
        }.getOrDefault(false)
    }

    /**
     * Silently pre-fetches the beginning (default 2.5 MB) of the upcoming remote track into SimpleCache
     * under the exact same customCacheKey (`track.id`) used by ExoPlayer, plus pre-warms its cover art.
     */
    suspend fun prefetchTrack(
        track: Track,
        httpClient: OkHttpClient,
        prefetchBytes: Long = 2_500_000L
    ) = withContext(Dispatchers.IO) {
        // Pre-warm cover art into Coil memory/disk cache regardless of local/remote
        track.coverArtUrl?.takeIf { it.isNotBlank() }?.let { url ->
            val key = track.coverArtKey?.let { "cover:${track.sourceId}:$it" }
            val req = ImageRequest.Builder(context.applicationContext)
                .data(url)
                .apply {
                    if (!key.isNullOrBlank()) {
                        memoryCacheKey(key)
                        diskCacheKey(key)
                    }
                }
                .size(512)
                .build()
            Coil.imageLoader(context.applicationContext).enqueue(req)
        }

        if (track.sourceType == SourceType.LOCAL || track.isDownloadedOffline) return@withContext
        val uriStr = track.effectivePlaybackUri
        if (uriStr.isBlank()) return@withContext
        if (!inFlightPrefetches.add(track.id)) return@withContext

        try {
            val simpleCache = getOrCreateCache()
            val alreadyCached = runCatching {
                simpleCache.getCachedBytes(track.id, 0L, prefetchBytes)
            }.getOrDefault(0L)
            if (alreadyCached >= prefetchBytes / 2L) return@withContext

            val okHttpFactory = OkHttpDataSource.Factory(httpClient)
                .setUserAgent("HeliumMusicPlayer/0.5.0")
            val upstreamFactory = DefaultDataSource.Factory(context.applicationContext, okHttpFactory)
            val cacheDataSource = CacheDataSource.Factory()
                .setCache(simpleCache)
                .setUpstreamDataSourceFactory(upstreamFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSourceForDownloading()

            val dataSpec = DataSpec.Builder()
                .setUri(Uri.parse(uriStr))
                .setKey(track.id)
                .setPosition(0L)
                .setLength(prefetchBytes)
                .build()

            runCatching {
                CacheWriter(cacheDataSource, dataSpec, null, null).cache()
            }
        } finally {
            inFlightPrefetches.remove(track.id)
        }
    }

    fun getCacheSizeBytes(): Long {
        return cache?.cacheSpace ?: runCatching {
            cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }.getOrDefault(0L)
    }

    @Synchronized
    fun clearCache() {
        runCatching {
            val active = cache
            if (active != null) {
                active.keys.toList().forEach { key ->
                    runCatching { active.removeResource(key) }
                }
            } else {
                cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            }
        }
    }

    @Synchronized
    fun release() {
        runCatching { cache?.release() }
        cache = null
    }
}
