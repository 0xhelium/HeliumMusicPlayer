package com.helium.musicplayer.data

import android.content.Context
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.db.LibraryCacheDao
import com.helium.musicplayer.data.db.OfflineTrackEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

class OfflineDownloadManager(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val cacheDao: LibraryCacheDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val offlineDir: File
        get() = File(context.filesDir, "offline_tracks").apply { mkdirs() }

    private val _activeDownloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, Float>> = _activeDownloads.asStateFlow()

    val offlineTracksFlow: Flow<List<OfflineTrackEntity>> = cacheDao.observeOfflineTracks()

    fun enqueueDownload(track: Track, onCompleted: (() -> Unit)? = null) {
        if (track.sourceType == SourceType.LOCAL) return
        if (_activeDownloads.value.containsKey(track.id)) return
        scope.launch {
            downloadTrackBlocking(track)
            onCompleted?.invoke()
        }
    }

    fun enqueueBatchDownload(tracks: List<Track>, onCompleted: (() -> Unit)? = null) {
        val remoteTracks = tracks.filter { it.sourceType != SourceType.LOCAL }
        if (remoteTracks.isEmpty()) return
        scope.launch {
            for (track in remoteTracks) {
                if (cacheDao.getOfflineTrack(track.id) == null) {
                    downloadTrackBlocking(track)
                }
            }
            onCompleted?.invoke()
        }
    }

    suspend fun deleteDownload(trackId: String) = withContext(Dispatchers.IO) {
        val entry = cacheDao.getOfflineTrack(trackId)
        if (entry != null) {
            runCatching { File(entry.localPath).delete() }
            cacheDao.deleteOfflineTrack(trackId)
        }
    }

    suspend fun clearAllDownloads() = withContext(Dispatchers.IO) {
        runCatching { offlineDir.listFiles()?.forEach { it.delete() } }
        cacheDao.clearAllOfflineTracks()
    }

    suspend fun getOfflinePathMap(): Map<String, String> = withContext(Dispatchers.IO) {
        cacheDao.getAllOfflineTracks()
            .filter { File(it.localPath).exists() }
            .associate { it.trackId to it.localPath }
    }

    private suspend fun downloadTrackBlocking(track: Track) {
        _activeDownloads.update { it + (track.id to 0f) }
        val ext = track.suffix?.lowercase()?.takeIf { it.length in 2..5 } ?: "audio"
        val safeName = sha256Short(track.id) + "." + ext
        val targetFile = File(offlineDir, safeName)
        val tmpFile = File(offlineDir, "$safeName.part")

        runCatching {
            val req = Request.Builder().url(track.streamUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body ?: error("Empty body")
                val total = body.contentLength()
                var written = 0L
                body.byteStream().use { input ->
                    tmpFile.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            written += read
                            if (total > 0L) {
                                val fraction = (written.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                _activeDownloads.update { it + (track.id to fraction) }
                            }
                        }
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                tmpFile.renameTo(targetFile)
                cacheDao.upsertOfflineTrack(
                    OfflineTrackEntity(
                        trackId = track.id,
                        sourceId = track.sourceId,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        localPath = targetFile.absolutePath,
                        fileSizeBytes = targetFile.length(),
                        downloadedAt = System.currentTimeMillis()
                    )
                )
            }
        }.onFailure {
            runCatching { tmpFile.delete() }
        }
        _activeDownloads.update { it - track.id }
    }

    private fun sha256Short(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
