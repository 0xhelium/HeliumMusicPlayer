package com.helium.musicplayer.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.helium.musicplayer.core.model.PlaybackUiState
import com.helium.musicplayer.core.model.RepeatMode
import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.SavedPlaybackSnapshot
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.SleepTimerState
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.LibraryRepository
import com.helium.musicplayer.data.ServerConfigStore
import com.helium.musicplayer.widget.HeliumWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PlaybackController(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val configStore: ServerConfigStore,
    val equalizerController: EqualizerController,
    private val cacheDao: com.helium.musicplayer.data.db.LibraryCacheDao? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var connectJob: Job? = null
    private var progressJob: Job? = null
    private var lyricsJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var persistJob: Job? = null

    private var scrobbledTrackId: String? = null
    private var recordedHistoryTrackId: String? = null
    private var loadedLyricsTrackId: String? = null
    private var lastWidgetTrackId: String? = null
    private var lastWidgetPlaying: Boolean? = null
    private val lyricsCache = object : LinkedHashMap<String, com.helium.musicplayer.core.model.Lyrics?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.helium.musicplayer.core.model.Lyrics?>?): Boolean {
            return size > 100
        }
    }
    private var activeQueue: List<Track> = emptyList()
    private var replayGainMode: ReplayGainMode = ReplayGainMode.TRACK
    private var bluetoothLyricsEnabled: Boolean = false
    private var lastPushedBtLyric: String? = null
    private var stopAfterCurrentTrack: Boolean = false
    private var restoredOnce: Boolean = false

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (stopAfterCurrentTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                stopAfterCurrentTrack = false
                controller?.pause()
                _state.update { it.copy(sleepTimer = SleepTimerState()) }
            }
            val current = findCurrentTrack(controller)
            if (current == null) {
                loadedLyricsTrackId = null
                scrobbledTrackId = null
                lastPushedBtLyric = null
                _state.update { it.copy(lyrics = null, isLoadingLyrics = false, lyricOffsetMs = 0L) }
                schedulePersistSnapshot()
                return
            }

            // Ignore same-track transitions (e.g. playlist edits or Bluetooth lyric metadata updates)
            if (current.id == loadedLyricsTrackId) {
                return
            }

            scrobbledTrackId = null
            recordedHistoryTrackId = null
            lastPushedBtLyric = null
            _state.update { it.copy(lyricOffsetMs = 0L) }
            applyReplayGain(current)
            loadLyricsFor(current)
            if (current.sourceType == SourceType.NAVIDROME) {
                scope.launch(Dispatchers.IO) {
                    libraryRepository.scrobble(current, submission = false)
                }
            }
            schedulePersistSnapshot()
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    errorMessage = "播放失败: ${error.localizedMessage ?: error.errorCodeName}"
                )
            }
        }
    }

    init {
        scope.launch {
            equalizerController.state.collect { eqState ->
                _state.update { it.copy(equalizer = eqState) }
            }
        }
        scope.launch {
            configStore.preferencesFlow.collect { prefs ->
                val prevBt = bluetoothLyricsEnabled
                replayGainMode = prefs.replayGainMode
                bluetoothLyricsEnabled = prefs.bluetoothLyricsEnabled
                applyReplayGain(_state.value.currentTrack)
                if (prevBt && !bluetoothLyricsEnabled) {
                    restoreCurrentTrackMetadataTitle()
                }
            }
        }
    }

    fun connect() {
        if (controller != null || connectJob?.isActive == true) return
        connectJob = scope.launch {
            runCatching {
                val token = SessionToken(
                    context,
                    ComponentName(context, HeliumPlaybackService::class.java)
                )
                val mc = MediaController.Builder(context, token).buildAsync().await()
                controller = mc
                mc.addListener(playerListener)
                if (!restoredOnce && mc.mediaItemCount == 0) {
                    restoredOnce = true
                    restoreSavedPlayback(mc)
                }
                syncFromPlayer(mc)
                startProgressLoop()
            }.onFailure { err ->
                _state.update {
                    it.copy(errorMessage = "无法连接播放服务: ${err.message}")
                }
            }
        }
    }

    private suspend fun restoreSavedPlayback(mc: MediaController) {
        val snapshot = configStore.loadPlaybackSnapshot() ?: return
        if (snapshot.queue.isEmpty()) return
        val safeIdx = snapshot.currentIndex.coerceIn(0, snapshot.queue.lastIndex)
        activeQueue = snapshot.queue
        mc.setMediaItems(snapshot.queue.map { it.toMediaItem() }, safeIdx, snapshot.positionMs.coerceAtLeast(0L))
        mc.shuffleModeEnabled = snapshot.shuffleEnabled
        mc.repeatMode = when (snapshot.repeatMode) {
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        }
        mc.prepare()
        val current = snapshot.queue[safeIdx]
        applyReplayGain(current)
        loadLyricsFor(current)
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        activeQueue = tracks
        val targetTrack = tracks[safeIndex]

        scope.launch {
            val mc = ensureController() ?: return@launch
            mc.setMediaItems(tracks.map { it.toMediaItem() }, safeIndex, 0L)
            mc.prepare()
            mc.play()
            scrobbledTrackId = null
            lastPushedBtLyric = null
            applyReplayGain(targetTrack)
            _state.update {
                it.copy(
                    currentTrack = targetTrack,
                    queue = tracks,
                    currentIndex = safeIndex,
                    lyricOffsetMs = 0L,
                    errorMessage = null
                )
            }
            loadLyricsFor(targetTrack)
            if (targetTrack.sourceType == SourceType.NAVIDROME) {
                launch(Dispatchers.IO) {
                    libraryRepository.scrobble(targetTrack, submission = false)
                }
            }
            schedulePersistSnapshot()
        }
    }

    fun playNext(track: Track) {
        if (activeQueue.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        scope.launch {
            val mc = ensureController() ?: return@launch
            val insertIndex = (mc.currentMediaItemIndex + 1).coerceIn(0, activeQueue.size)
            val updated = activeQueue.toMutableList().apply { add(insertIndex, track) }
            activeQueue = updated
            mc.addMediaItem(insertIndex, track.toMediaItem())
            syncFromPlayer(mc)
            schedulePersistSnapshot()
        }
    }

    fun addToQueue(track: Track) {
        if (activeQueue.isEmpty()) {
            playQueue(listOf(track), 0)
            return
        }
        scope.launch {
            val mc = ensureController() ?: return@launch
            activeQueue = activeQueue + track
            mc.addMediaItem(track.toMediaItem())
            syncFromPlayer(mc)
            schedulePersistSnapshot()
        }
    }

    fun removeFromQueue(index: Int) {
        val mc = controller ?: return
        if (index !in activeQueue.indices) return
        val updated = activeQueue.toMutableList().apply { removeAt(index) }
        activeQueue = updated
        mc.removeMediaItem(index)
        syncFromPlayer(mc)
        schedulePersistSnapshot()
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val mc = controller ?: return
        if (fromIndex !in activeQueue.indices || toIndex !in activeQueue.indices || fromIndex == toIndex) return
        val updated = activeQueue.toMutableList()
        val moved = updated.removeAt(fromIndex)
        updated.add(toIndex, moved)
        activeQueue = updated
        mc.moveMediaItem(fromIndex, toIndex)
        syncFromPlayer(mc)
        schedulePersistSnapshot()
    }

    fun clearQueue() {
        val mc = controller ?: return
        activeQueue = emptyList()
        mc.clearMediaItems()
        syncFromPlayer(mc)
        schedulePersistSnapshot()
    }

    fun skipToQueueIndex(index: Int) {
        val mc = controller ?: return
        if (index in 0 until mc.mediaItemCount) {
            mc.seekTo(index, 0L)
            mc.play()
        }
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) {
            mc.pause()
        } else {
            if (mc.playbackState == Player.STATE_IDLE && mc.mediaItemCount > 0) {
                mc.prepare()
            }
            mc.play()
        }
    }

    fun skipNext() {
        val mc = controller ?: return
        if (mc.hasNextMediaItem()) {
            mc.seekToNextMediaItem()
        } else if (mc.mediaItemCount > 0) {
            mc.seekTo(0, 0L)
        }
    }

    fun skipPrevious() {
        val mc = controller ?: return
        if (mc.currentPosition > 3500L) {
            mc.seekTo(0L)
        } else if (mc.hasPreviousMediaItem()) {
            mc.seekToPreviousMediaItem()
        } else {
            mc.seekTo(0L)
        }
    }

    fun seekTo(positionMs: Long) {
        val mc = controller ?: return
        mc.seekTo(positionMs.coerceAtLeast(0L))
        _state.update { it.copy(positionMs = positionMs.coerceAtLeast(0L)) }
    }

    fun toggleShuffle() {
        val mc = controller ?: return
        mc.shuffleModeEnabled = !mc.shuffleModeEnabled
        syncFromPlayer(mc)
        schedulePersistSnapshot()
    }

    fun cycleRepeatMode() {
        val mc = controller ?: return
        mc.repeatMode = when (mc.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncFromPlayer(mc)
        schedulePersistSnapshot()
    }

    fun adjustLyricOffset(deltaMs: Long) {
        _state.update { it.copy(lyricOffsetMs = (it.lyricOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L)) }
    }

    fun resetLyricOffset() {
        _state.update { it.copy(lyricOffsetMs = 0L) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        stopAfterCurrentTrack = false
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimer = SleepTimerState()) }
            return
        }
        val endTimeMs = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerJob = scope.launch {
            while (isActive) {
                val remaining = (endTimeMs - System.currentTimeMillis()).coerceAtLeast(0L)
                _state.update {
                    it.copy(
                        sleepTimer = SleepTimerState(
                            active = remaining > 0L,
                            stopAfterCurrentTrack = false,
                            remainingMs = remaining
                        )
                    )
                }
                if (remaining == 0L) {
                    controller?.pause()
                    break
                }
                delay(1000L)
            }
        }
    }

    fun setSleepAfterCurrentTrack() {
        sleepTimerJob?.cancel()
        stopAfterCurrentTrack = true
        _state.update {
            it.copy(
                sleepTimer = SleepTimerState(
                    active = true,
                    stopAfterCurrentTrack = true,
                    remainingMs = 0L
                )
            )
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        stopAfterCurrentTrack = false
        _state.update { it.copy(sleepTimer = SleepTimerState()) }
    }

    fun updateTrackStarred(trackId: String, starred: Boolean) {
        activeQueue = activeQueue.map {
            if (it.id == trackId) it.copy(isStarred = starred) else it
        }
        _state.update { state ->
            state.copy(
                queue = activeQueue,
                currentTrack = state.currentTrack?.let {
                    if (it.id == trackId) it.copy(isStarred = starred) else it
                }
            )
        }
    }

    fun updateTrackOfflinePath(trackId: String, offlinePath: String?) {
        activeQueue = activeQueue.map {
            if (it.id == trackId) it.copy(offlineFilePath = offlinePath) else it
        }
        _state.update { state ->
            state.copy(
                queue = activeQueue,
                currentTrack = state.currentTrack?.let {
                    if (it.id == trackId) it.copy(offlineFilePath = offlinePath) else it
                }
            )
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun release() {
        progressJob?.cancel()
        lyricsJob?.cancel()
        sleepTimerJob?.cancel()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
    }

    private suspend fun ensureController(): MediaController? {
        controller?.let { return it }
        connect()
        connectJob?.join()
        return controller
    }

    private fun applyReplayGain(track: Track?) {
        val result = ReplayGainCalculator.computeVolume(track, replayGainMode)
        controller?.volume = result.linearVolume
        _state.update { it.copy(activeReplayGainDb = result.appliedGainDb) }
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        var tick = 0
        progressJob = scope.launch {
            while (isActive) {
                val mc = controller
                if (mc != null && mc.mediaItemCount > 0) {
                    val pos = mc.currentPosition.coerceAtLeast(0L)
                    val dur = mc.duration.takeIf { it > 0L }
                        ?: _state.value.currentTrack?.durationMs
                        ?: 0L
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur
                        )
                    }
                    maybeSubmitScrobble(pos, dur)
                    maybePushBluetoothLyric(pos)
                    tick++
                    if (tick % 40 == 0 && mc.isPlaying) {
                        schedulePersistSnapshot()
                    }
                }
                delay(250L)
            }
        }
    }

    private fun maybePushBluetoothLyric(positionMs: Long) {
        if (!bluetoothLyricsEnabled) return
        val curState = _state.value
        if (!curState.isPlaying) return
        val lines = curState.lyrics?.syncedLines ?: return
        if (lines.isEmpty()) return
        val adjustedPos = positionMs + curState.lyricOffsetMs
        val activeLine = lines.lastOrNull { it.timestampMs <= adjustedPos + 150L }?.text ?: return
        if (activeLine == lastPushedBtLyric) return
        lastPushedBtLyric = activeLine
        val mc = controller ?: return
        val currentIdx = mc.currentMediaItemIndex
        val currentItem = mc.currentMediaItem ?: return
        val updatedMeta = currentItem.mediaMetadata.buildUpon()
            .setTitle(activeLine)
            .build()
        runCatching {
            mc.replaceMediaItem(
                currentIdx,
                currentItem.buildUpon().setMediaMetadata(updatedMeta).build()
            )
        }
    }

    private fun restoreCurrentTrackMetadataTitle() {
        val mc = controller ?: return
        val track = _state.value.currentTrack ?: return
        val currentIdx = mc.currentMediaItemIndex
        val currentItem = mc.currentMediaItem ?: return
        val restoredMeta = currentItem.mediaMetadata.buildUpon()
            .setTitle(track.title)
            .build()
        runCatching {
            mc.replaceMediaItem(
                currentIdx,
                currentItem.buildUpon().setMediaMetadata(restoredMeta).build()
            )
        }
    }

    private fun maybeSubmitScrobble(positionMs: Long, durationMs: Long) {
        val track = _state.value.currentTrack ?: return
        if (durationMs <= 0L) return

        // Record local listening history once played past 15s or 40% of duration
        val historyThreshold = minOf((durationMs * 2L) / 5L, 15_000L).coerceAtLeast(4_000L)
        if (recordedHistoryTrackId != track.id && positionMs >= historyThreshold) {
            recordedHistoryTrackId = track.id
            cacheDao?.let { dao ->
                val listened = durationMs.coerceAtLeast(positionMs)
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        dao.insertPlayHistory(
                            com.helium.musicplayer.data.db.PlayHistoryEntity(
                                trackId = track.id,
                                title = track.title,
                                artist = track.artist,
                                album = track.album,
                                albumId = track.albumId,
                                artistId = track.artistId,
                                sourceId = track.sourceId,
                                sourceName = track.sourceName,
                                coverArtUrl = track.coverArtUrl,
                                coverArtKey = track.coverArtKey,
                                playedAtMs = System.currentTimeMillis(),
                                listenedMs = listened
                            )
                        )
                    }
                }
            }
        }

        if (track.sourceType != SourceType.NAVIDROME) return
        if (scrobbledTrackId == track.id) return
        val thresholdMs = minOf(durationMs / 2L, 240_000L)
        if (positionMs >= thresholdMs && thresholdMs > 10_000L) {
            scrobbledTrackId = track.id
            scope.launch(Dispatchers.IO) {
                libraryRepository.scrobble(track, submission = true)
            }
        }
    }

    private fun schedulePersistSnapshot() {
        persistJob?.cancel()
        persistJob = scope.launch(Dispatchers.IO) {
            delay(500L)
            val s = _state.value
            configStore.savePlaybackSnapshot(
                SavedPlaybackSnapshot(
                    queue = activeQueue,
                    currentIndex = s.currentIndex,
                    positionMs = s.positionMs,
                    shuffleEnabled = s.shuffleEnabled,
                    repeatMode = s.repeatMode
                )
            )
        }
    }

    private fun syncFromPlayer(player: Player) {
        val index = player.currentMediaItemIndex
        val currentTrack = findCurrentTrack(player)
        val dur = player.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L
        _state.update { state ->
            state.copy(
                currentTrack = currentTrack,
                queue = activeQueue,
                currentIndex = index,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = dur,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                    else -> RepeatMode.OFF
                }
            )
        }
        val updatedState = _state.value
        val curId = updatedState.currentTrack?.id
        if (curId != lastWidgetTrackId || updatedState.isPlaying != lastWidgetPlaying) {
            lastWidgetTrackId = curId
            lastWidgetPlaying = updatedState.isPlaying
            HeliumWidgetProvider.updateAllWidgets(context, updatedState)
        }
    }

    private fun findCurrentTrack(player: Player?): Track? {
        if (player == null) return null
        val mediaId = player.currentMediaItem?.mediaId
        if (mediaId != null) {
            activeQueue.firstOrNull { it.id == mediaId }?.let { return it }
        }
        val idx = player.currentMediaItemIndex
        return activeQueue.getOrNull(idx)
    }

    private fun loadLyricsFor(track: Track) {
        if (loadedLyricsTrackId == track.id && (_state.value.isLoadingLyrics || _state.value.lyrics != null)) {
            return
        }
        loadedLyricsTrackId = track.id
        if (lyricsCache.containsKey(track.id)) {
            lyricsJob?.cancel()
            _state.update { it.copy(lyrics = lyricsCache[track.id], isLoadingLyrics = false) }
            return
        }
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            _state.update { it.copy(lyrics = null, isLoadingLyrics = true) }
            val result = libraryRepository.getLyrics(track).getOrNull()
            lyricsCache[track.id] = result
            if (_state.value.currentTrack?.id == track.id) {
                _state.update { it.copy(lyrics = result, isLoadingLyrics = false) }
            }
        }
    }

    private fun Track.toMediaItem(): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
        coverArtUrl?.let { url ->
            runCatching { Uri.parse(url) }.getOrNull()?.let { metadataBuilder.setArtworkUri(it) }
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(effectivePlaybackUri)
            .setCustomCacheKey(id)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }
}
