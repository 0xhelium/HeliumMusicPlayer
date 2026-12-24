package com.helium.musicplayer

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.helium.musicplayer.data.LibraryRepository
import com.helium.musicplayer.data.NetworkQualityMonitor
import com.helium.musicplayer.data.OfflineDownloadManager
import com.helium.musicplayer.data.ServerConfigStore
import com.helium.musicplayer.data.db.HeliumDatabase
import com.helium.musicplayer.player.AudioCacheManager
import com.helium.musicplayer.player.EqualizerController
import com.helium.musicplayer.player.PlaybackController
import com.helium.musicplayer.source.RemoteAuthHeaderStore
import com.helium.musicplayer.source.local.LocalMusicSource
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val authHeaderStore: RemoteAuthHeaderStore = RemoteAuthHeaderStore()

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(authHeaderStore.createInterceptor())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val database: HeliumDatabase = HeliumDatabase.create(appContext)
    val serverConfigStore: ServerConfigStore = ServerConfigStore(appContext)
    val networkMonitor: NetworkQualityMonitor = NetworkQualityMonitor(appContext)
    val audioCacheManager: AudioCacheManager = AudioCacheManager(appContext)
    val equalizerController: EqualizerController = EqualizerController()

    val offlineDownloadManager: OfflineDownloadManager = OfflineDownloadManager(
        context = appContext,
        httpClient = httpClient,
        cacheDao = database.libraryCacheDao()
    )

    val localMusicSource: LocalMusicSource = LocalMusicSource(
        context = appContext,
        cacheDao = database.libraryCacheDao()
    )

    val libraryRepository: LibraryRepository = LibraryRepository(
        localSource = localMusicSource,
        httpClient = httpClient,
        cacheDao = database.libraryCacheDao(),
        authStore = authHeaderStore,
        networkMonitor = networkMonitor,
        offlineDownloadManager = offlineDownloadManager
    )

    val coverCacheDir: java.io.File = appContext.cacheDir.resolve("cover_art_cache")

    fun getCoverCacheSizeBytes(): Long = runCatching {
        coverCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun clearCoverCache() {
        runCatching {
            coil.Coil.imageLoader(appContext).memoryCache?.clear()
            coil.Coil.imageLoader(appContext).diskCache?.clear()
            coverCacheDir.listFiles()?.forEach { it.deleteRecursively() }
        }
    }

    val updateChecker: com.helium.musicplayer.update.GitHubUpdateChecker =
        com.helium.musicplayer.update.GitHubUpdateChecker(httpClient = httpClient)

    val deepSeekService: com.helium.musicplayer.data.ai.DeepSeekService =
        com.helium.musicplayer.data.ai.DeepSeekService(baseHttpClient = httpClient)

    val metadataEnrichmentService: com.helium.musicplayer.data.metadata.MetadataEnrichmentService =
        com.helium.musicplayer.data.metadata.MetadataEnrichmentService(
            httpClient = httpClient,
            cacheDao = database.libraryCacheDao()
        )

    val playbackController: PlaybackController = PlaybackController(
        context = appContext,
        libraryRepository = libraryRepository,
        configStore = serverConfigStore,
        equalizerController = equalizerController,
        audioCacheManager = audioCacheManager,
        httpClient = httpClient,
        deepSeekService = deepSeekService,
        metadataEnrichmentService = metadataEnrichmentService,
        cacheDao = database.libraryCacheDao()
    )
}

class HeliumApplication : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    val coverArtCacheDir: java.io.File
        get() = cacheDir.resolve("cover_art_cache")

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { container.httpClient }
            .respectCacheHeaders(false)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(coverArtCacheDir)
                    .maxSizeBytes(256L * 1024 * 1024)
                    .build()
            }
            .crossfade(150)
            .build()
    }
}
