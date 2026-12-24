package com.helium.musicplayer.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

@OptIn(UnstableApi::class)
class AudioCacheManager(
    private val context: Context,
    maxCacheMb: Int = 1024
) {
    private val cacheDir: File = File(context.cacheDir, "media_stream_cache").apply { mkdirs() }
    private val dbProvider = StandaloneDatabaseProvider(context.applicationContext)

    @Volatile
    private var cache: SimpleCache? = null

    @Volatile
    private var currentLimitBytes: Long = maxCacheMb.coerceAtLeast(128).toLong() * 1024L * 1024L

    @Synchronized
    fun getOrCreateCache(): SimpleCache {
        cache?.let { return it }
        val evictor = LeastRecentlyUsedCacheEvictor(currentLimitBytes)
        return SimpleCache(cacheDir, evictor, dbProvider).also { cache = it }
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
