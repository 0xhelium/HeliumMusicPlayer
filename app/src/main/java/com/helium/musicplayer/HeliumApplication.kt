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

    val playbackController: PlaybackController = PlaybackController(
        context = appContext,
        libraryRepository = libraryRepository,
        configStore = serverConfigStore,
        equalizerController = equalizerController
    )
}

class HeliumApplication : Application(), ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { container.httpClient }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("cover_art_cache"))
                    .maxSizeBytes(128L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
