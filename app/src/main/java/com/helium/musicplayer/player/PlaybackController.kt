package com.helium.musicplayer.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Looper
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
    private val audioCacheManager: AudioCacheManager? = null,
    private val httpClient: okhttp3.OkHttpClient? = null,
    private val deepSeekService: com.helium.musicplayer.data.ai.DeepSeekService? = null,
    private val metadataEnrichmentService: com.helium.musicplayer.data.metadata.MetadataEnrichmentService? = null,
    private val cacheDao: com.helium.musicplayer.data.db.LibraryCacheDao? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var connectJob: Job? = null
    private var progressJob: Job? = null
    private var lyricsJob: Job? = null
    private var coverEnrichJob: Job? = null
    private var translateJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var persistJob: Job? = null
    private var fadeJob: Job? = null
    private var autoplayJob: Job? = null
    private var rematchJob: Job? = null

    private var queueGeneration: Long = 0L
    private var scrobbledTrackId: String? = null
    private var recordedHistoryTrackId: String? = null
    private var recordedHistoryRowId: Long? = null
    private var currentTrackListenedMs: Long = 0L
    private var lastListenedTrackId: String? = null
    private var lastProgressSampleWallMs: Long = 0L
    private var lastPersistedListenedMs: Long = 0L
    private var loadedLyricsTrackId: String? = null
    private var prefetchedForTrackId: String? = null
    private var autoplayTriggeredForTrackId: String? = null
    private var lastWidgetTrackId: String? = null
    private var lastWidgetPlaying: Boolean? = null
    private val lyricsCache = object : LinkedHashMap<String, com.helium.musicplayer.core.model.Lyrics?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, com.helium.musicplayer.core.model.Lyrics?>?): Boolean {
            return size > 100
        }
    }
    private var activeQueue: List<Track> = emptyList()
    private var libraryCatalogSnapshot: List<Track> = emptyList()
    private var latestPreferences: com.helium.musicplayer.data.AppPreferences =
        com.helium.musicplayer.data.AppPreferences()
    private var replayGainMode: ReplayGainMode = ReplayGainMode.TRACK
    private var baseLinearVolume: Float = 1f
    private var crossfadeDurationSec: Int = 0
    private var autoplayEnabled: Boolean = true
    private var offlineModeEnabled: Boolean = false
    private var bluetoothLyricsEnabled: Boolean = false
    private var vivoOriginOsCardEnabled: Boolean = true
    private var playbackSpeed: Float = 1.0f
    private var lastPushedBtLyric: String? = null
    private var lastVivoLyricsPushMs: Long = 0L
    private var stopAfterCurrentTrack: Boolean = false
    private var restoredOnce: Boolean = false

    fun updateCatalogSnapshot(tracks: List<Track>) {
        libraryCatalogSnapshot = tracks
    }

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
                _state.update {
                    it.copy(
                        lyrics = null,
                        isLoadingLyrics = false,
                        isTranslatingLyrics = false,
                        hasAiTranslation = false,
                        lyricOffsetMs = 0L
                    )
                }
                schedulePersistSnapshot()
                return
            }

            // Ignore same-track transitions (e.g. playlist edits or Bluetooth lyric metadata updates)
            if (current.id == loadedLyricsTrackId) {
                return
            }

            flushCurrentTrackListenedDuration()
            resetListeningTracker(current.id)
            scrobbledTrackId = null
            recordedHistoryTrackId = null
            prefetchedForTrackId = null
            lastPushedBtLyric = null
            _state.update { it.copy(lyricOffsetMs = 0L, isTranslatingLyrics = false) }
            applyReplayGain(current)
            if (crossfadeDurationSec > 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                rampVolume(from = 0.12f, to = baseLinearVolume, durationMs = (crossfadeDurationSec * 550L).coerceIn(600L, 2500L))
            }
            maybeRestoreLongTrackResume(current)
            loadLyricsFor(current)
            maybeEnrichMissingCover(current)
            maybeTriggerAutoplayIfNeeded(current)
            if (!offlineModeEnabled && current.sourceType == SourceType.NAVIDROME) {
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
                val prevVivo = vivoOriginOsCardEnabled
                latestPreferences = prefs
                replayGainMode = prefs.replayGainMode
                bluetoothLyricsEnabled = prefs.bluetoothLyricsEnabled
                vivoOriginOsCardEnabled = prefs.vivoOriginOsCardEnabled
                crossfadeDurationSec = prefs.crossfadeDurationSec
                autoplayEnabled = prefs.autoplayEnabled
                offlineModeEnabled = prefs.offlineModeEnabled
                playbackSpeed = prefs.playbackSpeed
                controller?.setPlaybackSpeed(playbackSpeed)
                _state.update {
                    it.copy(
                        autoplayEnabled = prefs.autoplayEnabled,
                        playbackSpeed = prefs.playbackSpeed
                    )
                }
                applyReplayGain(_state.value.currentTrack)
                if (prevBt && !bluetoothLyricsEnabled) {
                    restoreCurrentTrackMetadataTitle()
                }
                if (prevVivo != vivoOriginOsCardEnabled) {
                    refreshVivoSessionMetadata()
                    if (vivoOriginOsCardEnabled) pushVivoLyricsNow(force = true)
                }
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        playbackSpeed = clamped
        controller?.setPlaybackSpeed(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
        scope.launch { configStore.setPlaybackSpeed(clamped) }
    }

    fun clearEnrichedCache() {
        lyricsCache.clear()
        loadedLyricsTrackId = null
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
                mc.setPlaybackSpeed(playbackSpeed)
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
        flushCurrentTrackListenedDuration()
        val gen = ++queueGeneration
        autoplayJob?.cancel()
        rematchJob?.cancel()
        fadeJob?.cancel()
        lyricsJob?.cancel()
        coverEnrichJob?.cancel()
        translateJob?.cancel()
        activeQueue = tracks
        val targetTrack = tracks[safeIndex]
        resetListeningTracker(targetTrack.id)

        scope.launch {
            val mc = ensureController() ?: return@launch
            if (gen != queueGeneration) return@launch
            val savedResumeMs = resolveResumePositionMs(targetTrack)
            if (gen != queueGeneration) return@launch
            mc.setMediaItems(tracks.map { it.toMediaItem() }, safeIndex, savedResumeMs)
            mc.setPlaybackSpeed(playbackSpeed)
            mc.prepare()
            applyReplayGain(targetTrack)
            mc.volume = 0.05f
            mc.play()
            rampVolume(from = 0.05f, to = baseLinearVolume, durationMs = 180L)
            scrobbledTrackId = null
            recordedHistoryTrackId = null
            prefetchedForTrackId = null
            autoplayTriggeredForTrackId = null
            lastPushedBtLyric = null
            _state.update {
                it.copy(
                    currentTrack = targetTrack,
                    queue = tracks,
                    currentIndex = safeIndex,
                    lyricOffsetMs = 0L,
                    isTranslatingLyrics = false,
                    isAppendingAutoplay = false,
                    lastSkipDirection = 1,
                    errorMessage = null
                )
            }
            loadLyricsFor(targetTrack)
            maybeEnrichMissingCover(targetTrack)
            maybeTriggerAutoplayIfNeeded(targetTrack)
            if (!offlineModeEnabled && targetTrack.sourceType == SourceType.NAVIDROME) {
                launch(Dispatchers.IO) {
                    libraryRepository.scrobble(targetTrack, submission = false)
                }
            }
            schedulePersistSnapshot()
        }
    }

    fun syncExternalQueue(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { syncExternalQueue(tracks, startIndex) }
            return
        }
        val safeIndex = startIndex.coerceIn(0, tracks.lastIndex)
        flushCurrentTrackListenedDuration()
        queueGeneration++
        autoplayJob?.cancel()
        rematchJob?.cancel()
        activeQueue = tracks
        val targetTrack = tracks[safeIndex]
        resetListeningTracker(targetTrack.id)
        scrobbledTrackId = null
        recordedHistoryTrackId = null
        prefetchedForTrackId = null
        autoplayTriggeredForTrackId = null
        lastPushedBtLyric = null
        _state.update {
            it.copy(
                currentTrack = targetTrack,
                queue = tracks,
                currentIndex = safeIndex,
                lyricOffsetMs = 0L,
                isTranslatingLyrics = false,
                isAppendingAutoplay = false,
                errorMessage = null
            )
        }
        schedulePersistSnapshot()
    }

    fun playNext(track: Track) {
        playNextBatch(listOf(track))
    }

    fun playNextBatch(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (activeQueue.isEmpty()) {
            playQueue(tracks, 0)
            return
        }
        scope.launch {
            val mc = ensureController() ?: return@launch
            val insertIndex = (mc.currentMediaItemIndex + 1).coerceIn(0, activeQueue.size)
            val updated = activeQueue.toMutableList().apply { addAll(insertIndex, tracks) }
            activeQueue = updated
            mc.addMediaItems(insertIndex, tracks.map { it.toMediaItem() })
            syncFromPlayer(mc)
            schedulePersistSnapshot()
        }
    }

    fun addToQueue(track: Track) {
        addTracksToQueue(listOf(track))
    }

    fun addTracksToQueue(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        if (activeQueue.isEmpty()) {
            playQueue(tracks, 0)
            return
        }
        scope.launch {
            val mc = ensureController() ?: return@launch
            activeQueue = activeQueue + tracks
            mc.addMediaItems(tracks.map { it.toMediaItem() })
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
        flushCurrentTrackListenedDuration()
        queueGeneration++
        fadeJob?.cancel()
        lyricsJob?.cancel()
        coverEnrichJob?.cancel()
        translateJob?.cancel()
        autoplayJob?.cancel()
        rematchJob?.cancel()
        activeQueue = emptyList()
        resetListeningTracker(null)
        loadedLyricsTrackId = null
        scrobbledTrackId = null
        recordedHistoryTrackId = null
        prefetchedForTrackId = null
        autoplayTriggeredForTrackId = null
        lastPushedBtLyric = null
        controller?.let { mc ->
            mc.stop()
            mc.clearMediaItems()
            mc.volume = baseLinearVolume
            syncFromPlayer(mc)
        }
        _state.update {
            it.copy(
                currentTrack = null,
                queue = emptyList(),
                currentIndex = 0,
                isPlaying = false,
                isBuffering = false,
                positionMs = 0L,
                durationMs = 0L,
                lyrics = null,
                isLoadingLyrics = false,
                isTranslatingLyrics = false,
                isAppendingAutoplay = false,
                hasAiTranslation = false,
                lyricOffsetMs = 0L,
                errorMessage = null
            )
        }
        schedulePersistSnapshot()
    }

    fun skipToQueueIndex(index: Int) {
        val mc = controller ?: return
        if (index in 0 until mc.mediaItemCount) {
            val dir = if (index >= mc.currentMediaItemIndex) 1 else -1
            _state.update { it.copy(lastSkipDirection = dir) }
            mc.seekTo(index, 0L)
            mc.play()
        }
    }

    fun pause() {
        withConnectedController { mc ->
            performPause(mc)
        }
    }

    private fun performPause(mc: MediaController) {
        fadeJob?.cancel()
        if (mc.playWhenReady || mc.isPlaying) {
            mc.pause()
            mc.volume = baseLinearVolume
            flushCurrentTrackListenedDuration()
        }
    }

    fun togglePlayPause() {
        withConnectedController { mc ->
            performTogglePlayPause(mc)
        }
    }

    private fun performTogglePlayPause(mc: MediaController) {
        fadeJob?.cancel()
        if (mc.playWhenReady || mc.isPlaying) {
            if (mc.isPlaying) {
                fadeJob = scope.launch {
                    val startVol = mc.volume.coerceAtLeast(0.05f)
                    val steps = 6
                    for (i in 1..steps) {
                        mc.volume = startVol * (1f - i / steps.toFloat())
                        delay(28L)
                    }
                    mc.pause()
                    mc.volume = baseLinearVolume
                    flushCurrentTrackListenedDuration()
                }
            } else {
                // Buffering with playWhenReady == true: pause immediately without fade
                mc.pause()
                mc.volume = baseLinearVolume
                flushCurrentTrackListenedDuration()
            }
        } else {
            if (mc.playbackState == Player.STATE_IDLE && mc.mediaItemCount > 0) {
                mc.prepare()
            }
            mc.volume = 0.05f
            mc.play()
            rampVolume(from = 0.05f, to = baseLinearVolume, durationMs = 190L)
        }
    }

    fun skipNext() {
        withConnectedController { mc ->
            performSkipNext(mc)
        }
    }

    private fun performSkipNext(mc: MediaController) {
        _state.update { it.copy(lastSkipDirection = 1) }
        if (mc.hasNextMediaItem()) {
            mc.seekToNextMediaItem()
        } else if (mc.mediaItemCount > 0) {
            mc.seekTo(0, 0L)
        }
    }

    fun skipPrevious() {
        withConnectedController { mc ->
            performSkipPrevious(mc)
        }
    }

    private fun performSkipPrevious(mc: MediaController) {
        _state.update { it.copy(lastSkipDirection = -1) }
        if (mc.currentPosition > 3500L) {
            mc.seekTo(0L)
        } else if (mc.hasPreviousMediaItem()) {
            mc.seekToPreviousMediaItem()
        } else {
            mc.seekTo(0L)
        }
    }

    fun handleWidgetAction(action: String, onFinished: () -> Unit = {}) {
        scope.launch {
            try {
                val mc = ensureController() ?: return@launch
                when (action) {
                    HeliumWidgetProvider.ACTION_PLAY_PAUSE -> performTogglePlayPause(mc)
                    HeliumWidgetProvider.ACTION_NEXT -> {
                        performSkipNext(mc)
                        if (!mc.playWhenReady && mc.mediaItemCount > 0) mc.play()
                    }
                    HeliumWidgetProvider.ACTION_PREV -> {
                        performSkipPrevious(mc)
                        if (!mc.playWhenReady && mc.mediaItemCount > 0) mc.play()
                    }
                }
                syncFromPlayer(mc)
            } finally {
                onFinished()
            }
        }
    }

    private fun withConnectedController(action: (MediaController) -> Unit) {
        val existing = controller
        if (existing != null) {
            action(existing)
            return
        }
        scope.launch {
            val mc = ensureController() ?: return@launch
            action(mc)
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
        refreshVivoSessionMetadata()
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
        refreshVivoSessionMetadata()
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
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { updateTrackStarred(trackId, starred) }
            return
        }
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
        if (_state.value.currentTrack?.id == trackId) {
            refreshVivoSessionMetadata()
        }
    }

    fun updateTrackOfflinePath(trackId: String, offlinePath: String?) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { updateTrackOfflinePath(trackId, offlinePath) }
            return
        }
        var updatedTrack: Track? = null
        activeQueue = activeQueue.map {
            if (it.id == trackId) {
                it.copy(offlineFilePath = offlinePath).also { t -> updatedTrack = t }
            } else it
        }
        _state.update { state ->
            state.copy(
                queue = activeQueue,
                currentTrack = state.currentTrack?.let {
                    if (it.id == trackId) it.copy(offlineFilePath = offlinePath) else it
                }
            )
        }
        val trackForPlayer = updatedTrack ?: return
        val mc = controller ?: return
        replaceTrackUriInPlayer(mc, trackForPlayer, offlineDeleted = offlinePath.isNullOrBlank())
        schedulePersistSnapshot()
    }

    fun clearAllOfflinePaths() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { clearAllOfflinePaths() }
            return
        }
        val affectedIds = activeQueue.filter { !it.offlineFilePath.isNullOrBlank() }.map { it.id }.toSet()
        if (affectedIds.isEmpty()) return
        activeQueue = activeQueue.map {
            if (it.id in affectedIds) it.copy(offlineFilePath = null) else it
        }
        _state.update { state ->
            state.copy(
                queue = activeQueue,
                currentTrack = state.currentTrack?.let {
                    if (it.id in affectedIds) it.copy(offlineFilePath = null) else it
                }
            )
        }
        val mc = controller
        if (mc != null) {
            activeQueue.filter { it.id in affectedIds }.forEach { track ->
                replaceTrackUriInPlayer(mc, track, offlineDeleted = true)
            }
        }
        schedulePersistSnapshot()
    }

    private fun replaceTrackUriInPlayer(mc: MediaController, track: Track, offlineDeleted: Boolean) {
        val currentIdx = mc.currentMediaItemIndex
        val count = mc.mediaItemCount
        for (i in 0 until count) {
            val item = mc.getMediaItemAt(i)
            if (item.mediaId != track.id) continue
            val newItem = track.toMediaItem()
            if (i != currentIdx) {
                runCatching { mc.replaceMediaItem(i, newItem) }
            } else if (offlineDeleted || !mc.isPlaying) {
                val pos = mc.currentPosition.coerceAtLeast(0L)
                val wasPlaying = mc.playWhenReady
                runCatching {
                    mc.replaceMediaItem(i, newItem)
                    if (offlineDeleted && pos > 0L) {
                        mc.seekTo(i, pos)
                        if (wasPlaying) mc.play()
                    }
                }
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun release() {
        flushCurrentTrackListenedDuration()
        progressJob?.cancel()
        lyricsJob?.cancel()
        translateJob?.cancel()
        sleepTimerJob?.cancel()
        fadeJob?.cancel()
        autoplayJob?.cancel()
        rematchJob?.cancel()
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
        baseLinearVolume = result.linearVolume
        if (fadeJob?.isActive != true) {
            controller?.volume = baseLinearVolume
        }
        _state.update { it.copy(activeReplayGainDb = result.appliedGainDb) }
    }

    private fun rampVolume(from: Float, to: Float, durationMs: Long) {
        val mc = controller ?: return
        fadeJob?.cancel()
        fadeJob = scope.launch {
            val steps = (durationMs / 25L).toInt().coerceIn(4, 60)
            val stepDelay = (durationMs / steps).coerceAtLeast(16L)
            for (i in 0..steps) {
                val frac = i / steps.toFloat()
                mc.volume = (from + (to - from) * frac).coerceIn(0f, 1f)
                delay(stepDelay)
            }
            mc.volume = to.coerceIn(0f, 1f)
        }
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
                    val now = System.currentTimeMillis()
                    val activeTrackId = _state.value.currentTrack?.id
                    if (activeTrackId != null && activeTrackId == lastListenedTrackId && mc.isPlaying) {
                        if (lastProgressSampleWallMs > 0L) {
                            val delta = (now - lastProgressSampleWallMs).coerceIn(0L, 1000L)
                            currentTrackListenedMs += delta
                        }
                        lastProgressSampleWallMs = now
                    } else {
                        lastProgressSampleWallMs = if (mc.isPlaying) now else 0L
                    }
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur
                        )
                    }
                    maybeSubmitScrobble(pos, dur)
                    maybePushBluetoothLyric(pos)
                    maybePrefetchUpcoming(mc, pos, dur)
                    maybeApplyCrossfadeOut(mc, pos, dur)
                    tick++
                    if (tick % 16 == 0 && mc.isPlaying) {
                        pushVivoLyricsNow(force = false)
                    }
                    if (tick % 20 == 0 && mc.isPlaying) {
                        flushCurrentTrackListenedDuration()
                    }
                    if (tick % 40 == 0 && mc.isPlaying) {
                        schedulePersistSnapshot()
                        maybePersistLongTrackResume(pos, dur)
                    }
                }
                delay(250L)
            }
        }
    }

    private fun maybePrefetchUpcoming(mc: MediaController, positionMs: Long, durationMs: Long) {
        if (offlineModeEnabled) return
        val cacheMgr = audioCacheManager ?: return
        val client = httpClient ?: return
        val current = _state.value.currentTrack ?: return
        if (durationMs < 15_000L) return
        if (prefetchedForTrackId == current.id) return
        val remaining = durationMs - positionMs
        if (positionMs < (durationMs * 0.55).toLong() && remaining > 35_000L) return

        prefetchedForTrackId = current.id
        val idx = mc.currentMediaItemIndex
        val upcoming = buildList {
            activeQueue.getOrNull(idx + 1)?.let { add(it) }
            activeQueue.getOrNull(idx + 2)?.let { add(it) }
        }
        if (upcoming.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            upcoming.forEach { nextTrack ->
                cacheMgr.prefetchTrack(nextTrack, client)
            }
        }
    }

    private fun maybeApplyCrossfadeOut(mc: MediaController, positionMs: Long, durationMs: Long) {
        if (crossfadeDurationSec <= 0 || !mc.isPlaying || durationMs <= 12_000L) return
        if (fadeJob?.isActive == true) return
        if (!mc.hasNextMediaItem() && mc.repeatMode == Player.REPEAT_MODE_OFF) return
        val fadeWindowMs = crossfadeDurationSec * 1000L
        val remainingMs = durationMs - positionMs
        if (remainingMs in 100L..fadeWindowMs) {
            val fraction = (remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0.08f, 1f)
            mc.volume = (baseLinearVolume * fraction).coerceIn(0.05f, 1f)
        } else if (remainingMs > fadeWindowMs + 1000L && kotlin.math.abs(mc.volume - baseLinearVolume) > 0.05f) {
            mc.volume = baseLinearVolume
        }
    }

    private suspend fun resolveResumePositionMs(track: Track): Long {
        if (track.durationMs < LONG_AUDIO_THRESHOLD_MS) return 0L
        val saved = cacheDao?.getTrackResume(track.id) ?: return 0L
        return if (saved.positionMs > 15_000L && saved.positionMs < track.durationMs - 20_000L) {
            saved.positionMs
        } else {
            0L
        }
    }

    private fun maybeRestoreLongTrackResume(track: Track) {
        if (track.durationMs < LONG_AUDIO_THRESHOLD_MS) return
        scope.launch {
            val resumeMs = resolveResumePositionMs(track)
            if (resumeMs > 15_000L && _state.value.currentTrack?.id == track.id) {
                controller?.seekTo(resumeMs)
            }
        }
    }

    private fun maybePersistLongTrackResume(positionMs: Long, durationMs: Long) {
        val track = _state.value.currentTrack ?: return
        if (durationMs < LONG_AUDIO_THRESHOLD_MS) return
        val dao = cacheDao ?: return
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (durationMs - positionMs <= 15_000L) {
                    dao.deleteTrackResume(track.id)
                } else if (positionMs >= 15_000L) {
                    dao.upsertTrackResume(
                        com.helium.musicplayer.data.db.TrackResumeEntity(
                            trackId = track.id,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    private fun maybeTriggerAutoplayIfNeeded(currentTrack: Track) {
        if (!autoplayEnabled) return
        val mc = controller ?: return
        if (mc.repeatMode != Player.REPEAT_MODE_OFF) return
        val idx = mc.currentMediaItemIndex
        if (idx < activeQueue.lastIndex - 1) return
        if (autoplayTriggeredForTrackId == currentTrack.id) return

        autoplayTriggeredForTrackId = currentTrack.id
        val gen = queueGeneration
        autoplayJob?.cancel()
        autoplayJob = scope.launch {
            _state.update { it.copy(isAppendingAutoplay = true) }
            val existingIds = activeQueue.map { it.id }.toSet()
            val similar = libraryRepository.getSimilarTracks(
                seedTrack = currentTrack,
                fallbackPool = libraryCatalogSnapshot,
                excludeIds = existingIds,
                count = 10,
                offlineModeEnabled = offlineModeEnabled
            )
            if (gen != queueGeneration) {
                _state.update { it.copy(isAppendingAutoplay = false) }
                return@launch
            }
            _state.update { it.copy(isAppendingAutoplay = false) }
            val mc = controller
            if (similar.isNotEmpty() && mc != null) {
                val currentIds = activeQueue.map { it.id }.toSet()
                val deduped = similar.filterNot { it.id in currentIds }
                if (deduped.isNotEmpty()) {
                    activeQueue = activeQueue + deduped
                    mc.addMediaItems(deduped.map { it.toMediaItem() })
                    syncFromPlayer(mc)
                    schedulePersistSnapshot()
                }
            }
        }
    }

    fun translateCurrentLyrics(
        apiKey: String,
        baseUrl: String,
        model: String,
        onFeedback: (String) -> Unit = {}
    ) {
        val track = _state.value.currentTrack ?: return
        val currentLyrics = _state.value.lyrics ?: return
        if (!currentLyrics.isSynced) {
            onFeedback("当前歌曲暂无可翻译的同步歌词")
            return
        }
        if (com.helium.musicplayer.data.metadata.MetadataEnrichmentService.isPredominantlyChineseLyrics(currentLyrics.syncedLines)) {
            onFeedback("当前歌词已是中文，无需翻译")
            return
        }
        val service = deepSeekService ?: return
        if (_state.value.isTranslatingLyrics) return

        translateJob?.cancel()
        translateJob = scope.launch {
            _state.update { it.copy(isTranslatingLyrics = true) }

            // Check Room cache first for instant 0-cost hit
            val cachedEntity = cacheDao?.getLyricTranslation(track.id)
            val translationMap = if (cachedEntity != null) {
                service.decodeTranslationsMap(cachedEntity.translatedLinesJson)
            } else {
                val res = service.translateSyncedLyrics(
                    apiKey = apiKey,
                    baseUrl = baseUrl,
                    model = model,
                    title = track.title,
                    artist = track.artist,
                    lines = currentLyrics.syncedLines
                )
                res.fold(
                    onSuccess = { map ->
                        cacheDao?.upsertLyricTranslation(
                            com.helium.musicplayer.data.db.LyricTranslationEntity(
                                trackId = track.id,
                                translatedLinesJson = service.encodeTranslationsMap(map),
                                updatedAtMs = System.currentTimeMillis()
                            )
                        )
                        map
                    },
                    onFailure = { err ->
                        _state.update { it.copy(isTranslatingLyrics = false) }
                        onFeedback(err.message ?: "歌词翻译失败")
                        return@launch
                    }
                )
            }

            if (translationMap.isNotEmpty()) {
                val mergedLines = currentLyrics.syncedLines.mapIndexed { idx, line ->
                    val zh = translationMap[idx]
                    if (!zh.isNullOrBlank()) line.copy(secondaryText = zh) else line
                }
                val updatedLyrics = currentLyrics.copy(syncedLines = mergedLines)
                lyricsCache[track.id] = updatedLyrics
                if (_state.value.currentTrack?.id == track.id) {
                    _state.update {
                        it.copy(
                            lyrics = updatedLyrics,
                            isTranslatingLyrics = false,
                            hasAiTranslation = true
                        )
                    }
                }
                onFeedback(if (cachedEntity != null) "已加载本地缓存双语译文" else "AI 双语歌词已翻译并缓存")
            } else {
                _state.update { it.copy(isTranslatingLyrics = false) }
                onFeedback("歌词未检测到需要翻译的外语内容")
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

    private fun resetListeningTracker(trackId: String?) {
        lastListenedTrackId = trackId
        currentTrackListenedMs = 0L
        lastProgressSampleWallMs = 0L
        recordedHistoryRowId = null
        lastPersistedListenedMs = 0L
    }

    private fun flushCurrentTrackListenedDuration() {
        val rowId = recordedHistoryRowId ?: return
        val dao = cacheDao ?: return
        val dur = _state.value.durationMs
        val listened = if (dur > 0L) currentTrackListenedMs.coerceAtMost(dur) else currentTrackListenedMs
        if (listened <= lastPersistedListenedMs + 500L) return
        lastPersistedListenedMs = listened
        scope.launch(Dispatchers.IO) {
            runCatching { dao.updatePlayHistoryListenedMs(rowId, listened) }
        }
    }

    private fun maybeSubmitScrobble(positionMs: Long, durationMs: Long) {
        val track = _state.value.currentTrack ?: return
        if (durationMs <= 0L) return
        if (lastListenedTrackId != track.id) {
            resetListeningTracker(track.id)
        }

        // Record local listening history once actually listened past 15s or 40% of duration
        val historyThreshold = minOf((durationMs * 2L) / 5L, 15_000L).coerceAtLeast(4_000L)
        if (recordedHistoryTrackId != track.id && currentTrackListenedMs >= historyThreshold) {
            recordedHistoryTrackId = track.id
            cacheDao?.let { dao ->
                val initialListened = currentTrackListenedMs.coerceAtMost(durationMs)
                lastPersistedListenedMs = initialListened
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        val rowId = dao.insertPlayHistory(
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
                                listenedMs = initialListened
                            )
                        )
                        scope.launch {
                            if (lastListenedTrackId == track.id && recordedHistoryTrackId == track.id) {
                                recordedHistoryRowId = rowId
                            }
                        }
                    }
                }
            }
        }

        if (offlineModeEnabled || track.sourceType != SourceType.NAVIDROME) return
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
        if (vivoOriginOsCardEnabled) {
            HeliumPlaybackService.notifyVivoQueueChanged(activeQueue.size)
        }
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
        reconcileActiveQueueWithPlayer(player)
        val index = player.currentMediaItemIndex
        val currentTrack = findCurrentTrack(player)
        val dur = player.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L
        _state.update { state ->
            state.copy(
                currentTrack = currentTrack,
                queue = activeQueue,
                currentIndex = index,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING && player.playWhenReady,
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

    private fun reconcileActiveQueueWithPlayer(player: Player) {
        val count = player.mediaItemCount
        if (count == 0) return
        val currentIdx = player.currentMediaItemIndex
        val currentMediaId = player.currentMediaItem?.mediaId
        val matchesBySizeAndCurrent = activeQueue.size == count &&
            (currentMediaId.isNullOrBlank() || activeQueue.getOrNull(currentIdx)?.id == currentMediaId)
        if (matchesBySizeAndCurrent) return

        val knownById = HashMap<String, Track>(activeQueue.size + libraryCatalogSnapshot.size)
        libraryCatalogSnapshot.forEach { knownById[it.id] = it }
        activeQueue.forEach { knownById[it.id] = it }

        val rebuilt = ArrayList<Track>(count)
        for (i in 0 until count) {
            val item = player.getMediaItemAt(i)
            val id = item.mediaId
            val resolved = knownById[id] ?: item.toFallbackTrack()
            if (resolved != null) rebuilt.add(resolved)
        }
        if (rebuilt.isNotEmpty()) {
            activeQueue = rebuilt
        }
    }

    private fun MediaItem.toFallbackTrack(): Track? {
        if (mediaId.isBlank()) return null
        val meta = mediaMetadata
        return Track(
            id = mediaId,
            sourceId = mediaId.substringBefore(':', "local"),
            sourceType = SourceType.LOCAL,
            sourceName = "",
            remoteId = mediaId.substringAfter(':', mediaId),
            title = meta.title?.toString().orEmpty().ifBlank { "未知曲目" },
            artist = meta.artist?.toString().orEmpty().ifBlank { "未知艺术家" },
            album = meta.albumTitle?.toString().orEmpty(),
            durationMs = meta.durationMs ?: 0L,
            streamUrl = localConfiguration?.uri?.toString().orEmpty(),
            coverArtUrl = meta.artworkUri?.toString(),
            isStarred = (meta.userRating as? androidx.media3.common.HeartRating)?.isHeart == true
        )
    }

    private fun findCurrentTrack(player: Player?): Track? {
        if (player == null) return null
        val mediaId = player.currentMediaItem?.mediaId
        if (!mediaId.isNullOrBlank()) {
            activeQueue.firstOrNull { it.id == mediaId }?.let { return it }
            libraryCatalogSnapshot.firstOrNull { it.id == mediaId }?.let { return it }
            return player.currentMediaItem?.toFallbackTrack()
        }
        val idx = player.currentMediaItemIndex
        return activeQueue.getOrNull(idx)
    }

    fun rematchCurrentTrackMetadata(onFeedback: (String) -> Unit = {}) {
        val track = _state.value.currentTrack ?: return
        val enricher = metadataEnrichmentService ?: return
        lyricsCache.remove(track.id)
        loadedLyricsTrackId = null
        rematchJob?.cancel()
        rematchJob = scope.launch {
            _state.update { it.copy(isLoadingLyrics = true) }
            val newCover = enricher.fetchMissingCoverUrl(track, latestPreferences, forceRefresh = true)
            val newLyrics = enricher.fetchMissingLyrics(track, latestPreferences, forceRefresh = true)
            if (!newCover.isNullOrBlank()) {
                applyEnrichedCoverToQueue(track.id, newCover)
            }
            val stillCurrent = _state.value.currentTrack?.id == track.id
            if (newLyrics != null && !newLyrics.isEmpty) {
                lyricsCache[track.id] = newLyrics
                if (stillCurrent) {
                    loadedLyricsTrackId = track.id
                    _state.update {
                        it.copy(
                            lyrics = newLyrics,
                            isLoadingLyrics = false,
                            hasAiTranslation = newLyrics.syncedLines.any { l -> !l.secondaryText.isNullOrBlank() }
                        )
                    }
                    pushVivoLyricsNow(force = true)
                }
            } else if (stillCurrent) {
                loadLyricsFor(track)
            }
            val parts = buildList {
                if (!newCover.isNullOrBlank()) add("封面")
                if (newLyrics != null && !newLyrics.isEmpty) add("歌词")
            }
            onFeedback(
                if (parts.isNotEmpty()) "已从公开接口补全：${parts.joinToString("、")}"
                else "暂未在公开接口匹配到更多元数据"
            )
        }
    }

    fun applyManualCover(trackId: String, coverUrl: String, sourceName: String = "手动替换") {
        scope.launch {
            metadataEnrichmentService?.saveManualCover(trackId, coverUrl, sourceName)
            applyEnrichedCoverToQueue(trackId, coverUrl)
            // Also update Media3 session artwork for the current item
            val mc = controller
            if (mc != null && _state.value.currentTrack?.id == trackId) {
                val curIdx = mc.currentMediaItemIndex
                val curItem = mc.currentMediaItem
                if (curItem != null) {
                    val uri = runCatching { Uri.parse(coverUrl) }.getOrNull()
                    val updatedMeta = curItem.mediaMetadata.buildUpon()
                        .setArtworkUri(uri)
                        .build()
                    runCatching {
                        mc.replaceMediaItem(curIdx, curItem.buildUpon().setMediaMetadata(updatedMeta).build())
                    }
                }
            }
        }
    }

    fun applyManualLyrics(
        trackId: String,
        syncedLrc: String?,
        plainText: String?,
        sourceName: String = "手动替换"
    ) {
        scope.launch {
            metadataEnrichmentService?.saveManualLyrics(trackId, syncedLrc, plainText, sourceName)
            val parsed = when {
                !syncedLrc.isNullOrBlank() -> com.helium.musicplayer.source.local.LrcParser.parse(syncedLrc)
                    ?: com.helium.musicplayer.core.model.Lyrics(plainText = syncedLrc.trim())
                !plainText.isNullOrBlank() -> com.helium.musicplayer.source.local.LrcParser.parse(plainText)
                    ?: com.helium.musicplayer.core.model.Lyrics(plainText = plainText.trim())
                else -> null
            }
            lyricsCache[trackId] = parsed
            if (_state.value.currentTrack?.id == trackId) {
                loadedLyricsTrackId = trackId
                _state.update {
                    it.copy(
                        lyrics = parsed,
                        isLoadingLyrics = false,
                        hasAiTranslation = parsed?.syncedLines?.any { l -> !l.secondaryText.isNullOrBlank() } == true
                    )
                }
                pushVivoLyricsNow(force = true)
            }
        }
    }

    private fun maybeEnrichMissingCover(track: Track) {
        val enricher = metadataEnrichmentService ?: return
        coverEnrichJob?.cancel()
        coverEnrichJob = scope.launch {
            // 1. Always check if the user previously saved a manual/enriched cover override in Room
            val cachedOverride = enricher.getCachedTrackEnrichment(track.id)?.coverUrl?.takeIf { it.isNotBlank() }
            if (cachedOverride != null && cachedOverride != track.coverArtUrl) {
                applyEnrichedCoverToQueue(track.id, cachedOverride)
                return@launch
            }
            // 2. Otherwise auto-enrich only when track has no cover art
            if (!track.coverArtUrl.isNullOrBlank()) return@launch
            if (!latestPreferences.metadataEnrichEnabled || !latestPreferences.enrichCoversEnabled) return@launch
            val coverUrl = enricher.fetchMissingCoverUrl(track, latestPreferences, forceRefresh = false)
            if (!coverUrl.isNullOrBlank()) {
                applyEnrichedCoverToQueue(track.id, coverUrl)
            }
        }
    }

    private fun applyEnrichedCoverToQueue(trackId: String, coverUrl: String) {
        val cacheBustKey = "enriched:$trackId:${coverUrl.hashCode()}"
        activeQueue = activeQueue.map {
            if (it.id == trackId) it.copy(coverArtUrl = coverUrl, coverArtKey = cacheBustKey) else it
        }
        _state.update { state ->
            val updatedCurrent = if (state.currentTrack?.id == trackId) {
                state.currentTrack.copy(coverArtUrl = coverUrl, coverArtKey = cacheBustKey)
            } else state.currentTrack
            state.copy(currentTrack = updatedCurrent, queue = activeQueue)
        }
    }

    private fun loadLyricsFor(track: Track) {
        if (loadedLyricsTrackId == track.id && (_state.value.isLoadingLyrics || _state.value.lyrics != null)) {
            return
        }
        loadedLyricsTrackId = track.id
        if (lyricsCache.containsKey(track.id)) {
            lyricsJob?.cancel()
            val cached = lyricsCache[track.id]
            _state.update {
                it.copy(
                    lyrics = cached,
                    isLoadingLyrics = false,
                    hasAiTranslation = cached?.syncedLines?.any { line -> !line.secondaryText.isNullOrBlank() } == true
                )
            }
            pushVivoLyricsNow(force = true)
            return
        }
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            _state.update { it.copy(lyrics = null, isLoadingLyrics = true, hasAiTranslation = false) }
            // 1. Check user's manual/cached Room lyrics override first
            val overrideEntity = metadataEnrichmentService?.getCachedTrackEnrichment(track.id)
            val cachedLrc = overrideEntity?.lyricsLrc?.takeIf { it.isNotBlank() }
            val cachedPlain = overrideEntity?.lyricsPlain?.takeIf { it.isNotBlank() }
            val overrideLyrics = when {
                cachedLrc != null ->
                    com.helium.musicplayer.source.local.LrcParser.parse(cachedLrc)
                cachedPlain != null ->
                    com.helium.musicplayer.source.local.LrcParser.parse(cachedPlain)
                        ?: com.helium.musicplayer.core.model.Lyrics(plainText = cachedPlain.trim())
                else -> null
            }?.takeUnless { it.isEmpty }

            val rawResult = overrideLyrics
                ?: libraryRepository.getLyrics(track).getOrNull()?.takeUnless { it.isEmpty }
                ?: metadataEnrichmentService?.fetchMissingLyrics(track, latestPreferences, forceRefresh = false)
            // Automatically merge any previously cached AI bilingual translation from Room (0 tokens, instant!)
            var hasTranslation = rawResult?.syncedLines?.any { !it.secondaryText.isNullOrBlank() } == true
            val finalLyrics = if (rawResult != null && rawResult.isSynced && !hasTranslation) {
                val cachedTranslation = cacheDao?.getLyricTranslation(track.id)
                val service = deepSeekService
                if (cachedTranslation != null && service != null) {
                    val map = service.decodeTranslationsMap(cachedTranslation.translatedLinesJson)
                    if (map.isNotEmpty()) {
                        hasTranslation = true
                        rawResult.copy(
                            syncedLines = rawResult.syncedLines.mapIndexed { idx, line ->
                                val zh = map[idx]
                                if (!zh.isNullOrBlank()) line.copy(secondaryText = zh) else line
                            }
                        )
                    } else rawResult
                } else rawResult
            } else rawResult

            lyricsCache[track.id] = finalLyrics
            if (_state.value.currentTrack?.id == track.id) {
                _state.update {
                    it.copy(
                        lyrics = finalLyrics,
                        isLoadingLyrics = false,
                        hasAiTranslation = hasTranslation
                    )
                }
                pushVivoLyricsNow(force = true)
            }
        }
    }

    fun refreshVivoSessionMetadata() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { refreshVivoSessionMetadata() }
            return
        }
        val mc = controller ?: return
        val track = _state.value.currentTrack ?: return
        val currentIdx = mc.currentMediaItemIndex
        val currentItem = mc.currentMediaItem ?: return
        val wholeLrc = VivoOriginOsCard.formatLyricsAsLrc(_state.value.lyrics)
        val updatedExtras = android.os.Bundle().apply {
            currentItem.mediaMetadata.extras?.let { putAll(it) }
            if (vivoOriginOsCardEnabled) {
                VivoOriginOsCard.applyMetadataExtras(this, mc.shuffleModeEnabled, mc.repeatMode)
                if (!wholeLrc.isNullOrBlank()) {
                    putString(VivoOriginOsCard.KEY_UCAR_LYRICS_WHOLE, wholeLrc)
                }
            } else {
                remove(VivoOriginOsCard.KEY_SUPPORT_EVENT)
                remove(VivoOriginOsCard.KEY_LOOP_MODE)
                remove(VivoOriginOsCard.KEY_UCAR_LYRICS_WHOLE)
            }
        }
        val updatedMeta = currentItem.mediaMetadata.buildUpon()
            .setUserRating(androidx.media3.common.HeartRating(track.isStarred))
            .setOverallRating(androidx.media3.common.HeartRating(track.isStarred))
            .setDurationMs(track.durationMs.takeIf { it > 0L })
            .setExtras(updatedExtras)
            .build()
        runCatching {
            mc.replaceMediaItem(
                currentIdx,
                currentItem.buildUpon().setMediaMetadata(updatedMeta).build()
            )
        }
    }

    private fun pushVivoLyricsNow(force: Boolean) {
        if (!vivoOriginOsCardEnabled) return
        val now = System.currentTimeMillis()
        if (!force && now - lastVivoLyricsPushMs < VivoOriginOsCard.LYRICS_RESEND_INTERVAL_MS - 300L) {
            return
        }
        val stateVal = _state.value
        val track = stateVal.currentTrack ?: return
        val lrc = VivoOriginOsCard.formatLyricsAsLrc(stateVal.lyrics) ?: return
        lastVivoLyricsPushMs = now
        if (force) {
            refreshVivoSessionMetadata()
        }
        HeliumPlaybackService.pushVivoLyrics(track.id, lrc)
    }

    private fun Track.toMediaItem(): MediaItem {
        val extras = android.os.Bundle().apply {
            if (vivoOriginOsCardEnabled) {
                val shuffle = controller?.shuffleModeEnabled ?: _state.value.shuffleEnabled
                val repeat = controller?.repeatMode ?: when (_state.value.repeatMode) {
                    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
                    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
                    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                }
                VivoOriginOsCard.applyMetadataExtras(this, shuffle, repeat)
            }
        }
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setSubtitle(artist)
            .setAlbumTitle(album)
            .setUserRating(androidx.media3.common.HeartRating(isStarred))
            .setOverallRating(androidx.media3.common.HeartRating(isStarred))
            .setDurationMs(durationMs.takeIf { it > 0L })
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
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

    companion object {
        private const val LONG_AUDIO_THRESHOLD_MS = 15L * 60_000L // 15 minutes
    }
}
