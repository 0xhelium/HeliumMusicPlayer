package com.helium.musicplayer.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.helium.musicplayer.HeliumApplication
import com.helium.musicplayer.MainActivity
import com.helium.musicplayer.data.db.toDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future

@OptIn(UnstableApi::class)
class HeliumPlaybackService : MediaLibraryService() {

    companion object {
        private const val ROOT_ID = "helium_root"
        private const val NODE_TRACKS = "helium_tracks"
        private const val NODE_STARRED = "helium_starred"
    }

    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val app = application as HeliumApplication
        val okHttpFactory = OkHttpDataSource.Factory(app.container.httpClient)
            .setUserAgent("HeliumMusicPlayer/0.2.0")
        val upstreamFactory = DefaultDataSource.Factory(this, okHttpFactory)
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(app.container.audioCacheManager.getOrCreateCache())
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val mediaSourceFactory = DefaultMediaSourceFactory(cacheDataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus= */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        app.container.equalizerController.attachToSession(player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                app.container.equalizerController.attachToSession(audioSessionId)
            }
        })

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callback = object : MediaLibrarySession.Callback {
            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val rootItem = MediaItem.Builder()
                    .setMediaId(ROOT_ID)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle("Helium Music")
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                            .build()
                    )
                    .build()
                return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
            }

            override fun onGetChildren(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                parentId: String,
                page: Int,
                pageSize: Int,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                return serviceScope.future {
                    val items: List<MediaItem> = when (parentId) {
                        ROOT_ID -> listOf(
                            browsableNode(NODE_TRACKS, "全部歌曲"),
                            browsableNode(NODE_STARRED, "我的收藏")
                        )

                        NODE_TRACKS, NODE_STARRED -> {
                            val prefs = app.container.serverConfigStore.preferencesFlow
                            val sourceIds = buildList {
                                add("local")
                                runCatching {
                                    prefs.first().servers.filter { it.enabled }.forEach { add(it.id) }
                                }
                            }
                            val cachedTracks = runCatching {
                                app.container.database.libraryCacheDao()
                                    .getTracks(sourceIds)
                                    .map { it.toDomain() }
                            }.getOrDefault(emptyList())
                            val pool = cachedTracks.ifEmpty {
                                app.container.playbackController.state.value.queue
                            }
                            val filtered = if (parentId == NODE_STARRED) {
                                pool.filter { it.isStarred }
                            } else {
                                pool
                            }
                            val from = (page * pageSize).coerceAtLeast(0)
                            val to = (from + pageSize).coerceAtMost(filtered.size)
                            if (from < to) {
                                filtered.subList(from, to).map { it.toBrowsableMediaItem() }
                            } else emptyList()
                        }

                        else -> emptyList()
                    }
                    LibraryResult.ofItemList(ImmutableList.copyOf(items), params)
                }
            }
        }

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, callback)
            .setSessionActivity(sessionActivityPendingIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaLibrarySession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }

    private fun browsableNode(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                    .build()
            )
            .build()

    private fun com.helium.musicplayer.core.model.Track.toBrowsableMediaItem(): MediaItem {
        val md = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        coverArtUrl?.let { url ->
            runCatching { Uri.parse(url) }.getOrNull()?.let { md.setArtworkUri(it) }
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(effectivePlaybackUri)
            .setCustomCacheKey(id)
            .setMediaMetadata(md.build())
            .build()
    }
}
