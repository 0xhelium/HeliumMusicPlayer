package com.helium.musicplayer.player

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.HeartRating
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Rating
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.helium.musicplayer.HeliumApplication
import com.helium.musicplayer.MainActivity
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.db.toDomain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

@OptIn(UnstableApi::class)
class HeliumPlaybackService : MediaLibraryService() {

    companion object {
        private const val ROOT_ID = "helium_root"
        private const val NODE_TRACKS = "helium_tracks"
        private const val NODE_STARRED = "helium_starred"

        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile
        private var activeSessionRef: WeakReference<MediaLibrarySession>? = null

        /**
         * Pushes whole-song LRC lyrics to vivo / iQOO OriginOS「原子随身听」and「原子岛」via MediaSession extras,
         * incrementally merging existing sessionExtras (matching SaltPlayer 13.1.0 behavior).
         */
        fun pushVivoLyrics(mediaId: String, lrc: String) {
            if (mediaId.isBlank() || lrc.isBlank()) return
            val session = activeSessionRef?.get() ?: return
            mainHandler.post {
                runCatching {
                    val activeMediaId = session.player.currentMediaItem?.mediaId
                        ?.takeIf { it.isNotBlank() }
                        ?: mediaId
                    val merged = Bundle(session.sessionExtras).apply {
                        putAll(VivoOriginOsCard.lyricsExtras(activeMediaId, lrc))
                    }
                    session.setSessionExtras(merged)
                }
            }
        }

        /**
         * Notifies vivo「原子随身听」that the current playback queue changed so its playlist drawer refreshes.
         */
        fun notifyVivoQueueChanged(itemCount: Int) {
            val session = activeSessionRef?.get() ?: return
            mainHandler.post {
                runCatching {
                    session.notifyChildrenChanged(
                        VivoOriginOsCard.LIST_CURRENT,
                        itemCount.coerceAtLeast(0),
                        null
                    )
                }
            }
        }
    }

    private var mediaLibrarySession: MediaLibrarySession? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? {
        // Rewrite vivo's private discovery action so Media3 returns its MediaBrowserServiceCompat binder
        return super.onBind(VivoOriginOsCard.browserIntent(intent))
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as HeliumApplication
        val okHttpFactory = OkHttpDataSource.Factory(app.container.httpClient)
            .setUserAgent("HeliumMusicPlayer/0.8.2")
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

        val vivoPlayModeCommand = SessionCommand(VivoOriginOsCard.ACTION_PLAY_MODE, Bundle.EMPTY)

        val callback = object : MediaLibrarySession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val isTrustedController = controller.isTrusted ||
                    controller.packageName == packageName ||
                    controller.packageName == VivoOriginOsCard.PACKAGE ||
                    session.isMediaNotificationController(controller) ||
                    session.isAutomotiveController(controller) ||
                    session.isAutoCompanionController(controller)
                if (!isTrustedController) {
                    return MediaSession.ConnectionResult.reject()
                }
                // Media3 1.11+ super.onConnect() returns a CALLBACK_NOT_IMPLEMENTED sentinel with
                // Player.Commands.EMPTY! Always build from DEFAULT_* commands so playback works.
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                    .buildUpon()
                    .add(vivoPlayModeCommand)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                    .setAvailableSessionCommands(sessionCommands)
                    .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == VivoOriginOsCard.ACTION_PLAY_MODE) {
                    val requestedMode = if (args.containsKey(VivoOriginOsCard.KEY_LOOP_MODE)) {
                        val intVal = args.getInt(VivoOriginOsCard.KEY_LOOP_MODE, -1)
                        if (intVal in 1..3) intVal else args.getLong(VivoOriginOsCard.KEY_LOOP_MODE, -1L).toInt()
                    } else {
                        val cur = VivoOriginOsCard.loopModeOf(
                            session.player.shuffleModeEnabled,
                            session.player.repeatMode
                        )
                        (cur % 3) + 1
                    }
                    VivoOriginOsCard.playModesOf(requestedMode)?.let { (shuffle, repeat) ->
                        session.player.shuffleModeEnabled = shuffle
                        session.player.repeatMode = repeat
                        app.container.playbackController.refreshVivoSessionMetadata()
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }

            override fun onSetRating(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                rating: Rating
            ): ListenableFuture<SessionResult> {
                val current = app.container.playbackController.state.value.currentTrack
                if (current != null && rating is HeartRating) {
                    val starred = rating.isHeart
                    return serviceScope.future {
                        val res = app.container.libraryRepository.setStarred(current, starred)
                        if (res.isSuccess) {
                            withContext(Dispatchers.Main.immediate) {
                                app.container.playbackController.updateTrackStarred(current.id, starred)
                            }
                            SessionResult(SessionResult.RESULT_SUCCESS)
                        } else {
                            SessionResult(SessionError.ERROR_UNKNOWN)
                        }
                    }
                }
                return super.onSetRating(session, controller, rating)
            }

            override fun onSetRating(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaId: String,
                rating: Rating
            ): ListenableFuture<SessionResult> {
                val current = app.container.playbackController.state.value.currentTrack
                if (current != null && (current.id == mediaId || mediaId.isBlank()) && rating is HeartRating) {
                    val starred = rating.isHeart
                    return serviceScope.future {
                        val res = app.container.libraryRepository.setStarred(current, starred)
                        if (res.isSuccess) {
                            withContext(Dispatchers.Main.immediate) {
                                app.container.playbackController.updateTrackStarred(current.id, starred)
                            }
                            SessionResult(SessionResult.RESULT_SUCCESS)
                        } else {
                            SessionResult(SessionError.ERROR_UNKNOWN)
                        }
                    }
                }
                return super.onSetRating(session, controller, mediaId, rating)
            }

            override fun onSetMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
                startIndex: Int,
                startPositionMs: Long
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
                val firstId = mediaItems.firstOrNull()?.mediaId.orEmpty()
                if (firstId == VivoOriginOsCard.EMPTY_LIST_MEDIA_ID) {
                    val curIdx = mediaSession.player.currentMediaItemIndex.coerceAtLeast(0)
                    val existing = List(mediaSession.player.mediaItemCount) { mediaSession.player.getMediaItemAt(it) }
                    return Futures.immediateFuture(
                        MediaSession.MediaItemsWithStartPosition(existing, curIdx, mediaSession.player.currentPosition)
                    )
                }
                // Only resolve external browser playFromMediaId requests (never touch in-app controller)
                if (controller.packageName == VivoOriginOsCard.PACKAGE && firstId.isNotBlank()) {
                    // Snapshot player state on main thread before hopping to IO
                    val shuffle = mediaSession.player.shuffleModeEnabled
                    val repeat = mediaSession.player.repeatMode
                    return serviceScope.future {
                        resolveExternalSelection(app, firstId, shuffle, repeat)
                            ?: MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs)
                    }
                }
                return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
            }

            override fun onGetLibraryRoot(
                session: MediaLibrarySession,
                browser: MediaSession.ControllerInfo,
                params: LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val rootId = if (browser.packageName == VivoOriginOsCard.PACKAGE) {
                    VivoOriginOsCard.ROOT_ID
                } else {
                    ROOT_ID
                }
                val rootItem = MediaItem.Builder()
                    .setMediaId(rootId)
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
                val shuffleSnap = session.player.shuffleModeEnabled
                val repeatSnap = session.player.repeatMode
                return serviceScope.future {
                    val items: List<MediaItem> = when (parentId) {
                        ROOT_ID -> listOf(
                            browsableNode(NODE_TRACKS, "全部歌曲"),
                            browsableNode(NODE_STARRED, "我的收藏")
                        )

                        VivoOriginOsCard.ROOT_ID -> listOf(
                            browsableNode(VivoOriginOsCard.LIST_CURRENT, "当前播放列表"),
                            browsableNode(VivoOriginOsCard.LIST_FAVORITE, "我的收藏"),
                            browsableNode(VivoOriginOsCard.LIST_LOCAL, "本地音乐")
                        )

                        VivoOriginOsCard.LIST_CURRENT -> {
                            val queue = app.container.playbackController.state.value.queue
                            val vivoPage = params?.extras?.getInt(VivoOriginOsCard.KEY_PAGE, page)?.coerceAtLeast(0)
                                ?: page.coerceAtLeast(0)
                            val effSize = if (pageSize in 1..200) pageSize else VivoOriginOsCard.PAGE_SIZE
                            buildVivoPagedItems(queue, vivoPage, effSize, shuffleSnap, repeatSnap)
                        }

                        VivoOriginOsCard.LIST_FAVORITE -> {
                            val pool = loadAllCachedTracks(app).filter { it.isStarred }
                            val vivoPage = params?.extras?.getInt(VivoOriginOsCard.KEY_PAGE, page)?.coerceAtLeast(0)
                                ?: page.coerceAtLeast(0)
                            val effSize = if (pageSize in 1..200) pageSize else VivoOriginOsCard.PAGE_SIZE
                            buildVivoPagedItems(pool, vivoPage, effSize, shuffleSnap, repeatSnap)
                        }

                        VivoOriginOsCard.LIST_LOCAL -> {
                            val pool = loadAllCachedTracks(app).filter { it.sourceType == SourceType.LOCAL }
                            val vivoPage = params?.extras?.getInt(VivoOriginOsCard.KEY_PAGE, page)?.coerceAtLeast(0)
                                ?: page.coerceAtLeast(0)
                            val effSize = if (pageSize in 1..200) pageSize else VivoOriginOsCard.PAGE_SIZE
                            buildVivoPagedItems(pool, vivoPage, effSize, shuffleSnap, repeatSnap)
                        }

                        NODE_TRACKS, NODE_STARRED -> {
                            val pool = loadAllCachedTracks(app)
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
        activeSessionRef = WeakReference(mediaLibrarySession)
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
        activeSessionRef = null
        serviceScope.cancel()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }

    private suspend fun loadAllCachedTracks(app: HeliumApplication): List<Track> {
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
        return cachedTracks.ifEmpty {
            app.container.playbackController.state.value.queue
        }
    }

    private suspend fun resolveExternalSelection(
        app: HeliumApplication,
        mediaId: String,
        shuffleEnabled: Boolean,
        repeatMode: Int
    ): MediaSession.MediaItemsWithStartPosition? {
        val queue = app.container.playbackController.state.value.queue
        val queueIdx = queue.indexOfFirst { it.id == mediaId }
        if (queueIdx >= 0) {
            withContext(Dispatchers.Main.immediate) {
                app.container.playbackController.syncExternalQueue(queue, queueIdx)
            }
            val items = queue.map { it.toBrowsableMediaItem(shuffleEnabled, repeatMode) }
            return MediaSession.MediaItemsWithStartPosition(items, queueIdx, 0L)
        }
        val allTracks = loadAllCachedTracks(app)
        val idx = allTracks.indexOfFirst { it.id == mediaId }
        if (idx >= 0) {
            withContext(Dispatchers.Main.immediate) {
                app.container.playbackController.syncExternalQueue(allTracks, idx)
            }
            val items = allTracks.map { it.toBrowsableMediaItem(shuffleEnabled, repeatMode) }
            return MediaSession.MediaItemsWithStartPosition(items, idx, 0L)
        }
        return null
    }

    private fun buildVivoPagedItems(
        source: List<Track>,
        page: Int,
        pageSize: Int,
        shuffle: Boolean,
        repeat: Int
    ): List<MediaItem> {
        if (source.isEmpty()) return emptyList()
        val from = (page * pageSize).coerceAtLeast(0)
        if (from >= source.size) return emptyList()
        val to = (from + pageSize).coerceAtMost(source.size)
        val hasMore = to < source.size
        val slice = source.subList(from, to)

        return slice.mapIndexed { idx, track ->
            val extra = if (idx == slice.lastIndex) {
                Bundle().apply {
                    putBoolean(VivoOriginOsCard.KEY_HAS_MORE, hasMore)
                    putInt(VivoOriginOsCard.KEY_PAGE, page + 1)
                }
            } else null
            track.toBrowsableMediaItem(shuffle, repeat, extra)
        }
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

    private fun Track.toBrowsableMediaItem(
        shuffleEnabled: Boolean = false,
        repeatMode: Int = Player.REPEAT_MODE_OFF,
        extraBundle: Bundle? = null
    ): MediaItem {
        val extras = Bundle().apply {
            VivoOriginOsCard.applyMetadataExtras(this, shuffleEnabled, repeatMode)
            extraBundle?.let { putAll(it) }
        }
        val md = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setSubtitle(artist)
            .setAlbumTitle(album)
            .setUserRating(HeartRating(isStarred))
            .setOverallRating(HeartRating(isStarred))
            .setDurationMs(durationMs.takeIf { it > 0L })
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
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
