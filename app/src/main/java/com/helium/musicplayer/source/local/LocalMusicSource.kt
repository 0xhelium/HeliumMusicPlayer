package com.helium.musicplayer.source.local

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.LocalScanMode
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.db.LibraryCacheDao
import com.helium.musicplayer.data.db.LocalFavoriteEntity
import com.helium.musicplayer.source.MusicSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class LocalScanConfig(
    val mode: LocalScanMode = LocalScanMode.ALL,
    val includedFolders: List<String> = emptyList(),
    val excludedFolders: List<String> = emptyList(),
    val minDurationSec: Int = 30
)

data class LocalAudioFolderInfo(
    val path: String,
    val displayName: String,
    val trackCount: Int,
    val isSafUri: Boolean = false
)

class LocalMusicSource(
    private val context: Context,
    private val cacheDao: LibraryCacheDao? = null
) : MusicSource {

    companion object {
        const val SOURCE_ID = "local"
        private val ALBUM_ART_URI: Uri by lazy { Uri.parse("content://media/external/audio/albumart") }
        private val AUDIO_EXTS = setOf("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav", "alac", "wma", "ape", "dsf")

        /**
         * Converts a SAF tree URI (e.g. content://com.android.externalstorage.documents/tree/primary%3AMusic%2FFLAC)
         * into a human-readable relative path when it points to primary external storage.
         */
        fun extractRelativePathFromTreeUri(uriString: String): String? {
            if (!uriString.startsWith("content://")) return normalizeFolderPath(uriString)
            return runCatching {
                val uri = Uri.parse(uriString)
                val docId = DocumentsContract.getTreeDocumentId(uri)
                if (docId.startsWith("primary:", ignoreCase = true)) {
                    normalizeFolderPath(docId.substringAfter(':'))
                } else {
                    null
                }
            }.getOrNull()
        }

        fun normalizeFolderPath(raw: String): String {
            var p = raw.trim().replace('\\', '/')
            val prefixes = listOf(
                "/storage/emulated/0/",
                "/sdcard/",
                "/mnt/sdcard/"
            )
            for (prefix in prefixes) {
                if (p.startsWith(prefix, ignoreCase = true)) {
                    p = p.substring(prefix.length)
                    break
                }
            }
            return p.trim('/')
        }

        fun folderMatchesRule(trackFolderPath: String, ruleEntry: String): Boolean {
            val normalizedTrack = normalizeFolderPath(trackFolderPath)
            val rulePath = extractRelativePathFromTreeUri(ruleEntry) ?: return false
            if (rulePath.isEmpty()) return true
            return normalizedTrack.equals(rulePath, ignoreCase = true) ||
                normalizedTrack.startsWith("$rulePath/", ignoreCase = true)
        }
    }

    override val sourceId: String = SOURCE_ID
    override val sourceType: SourceType = SourceType.LOCAL
    override val displayName: String = "本地音乐"

    @Volatile
    private var scanConfig: LocalScanConfig = LocalScanConfig()

    @Volatile
    private var cachedTracks: List<Track> = emptyList()

    private val memoryStarredIds = mutableSetOf<String>()

    fun updateScanConfig(config: LocalScanConfig) {
        if (scanConfig != config) {
            scanConfig = config
            cachedTracks = emptyList()
        }
    }

    fun clearCache() {
        cachedTracks = emptyList()
    }

    private suspend fun loadStarredIds(): Set<String> {
        val dao = cacheDao ?: return memoryStarredIds
        return runCatching { dao.getAllLocalFavoriteIds().toSet() }
            .getOrDefault(memoryStarredIds)
    }

    /**
     * Discovers all folders on device currently indexed by MediaStore as containing audio files,
     * sorted by track count descending so users can pick/exclude folders with one tap.
     */
    @Suppress("DEPRECATION")
    suspend fun discoverAudioFolders(): List<LocalAudioFolderInfo> = withContext(Dispatchers.IO) {
        val folderCounts = LinkedHashMap<String, Int>()
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
        }.toTypedArray()

        val cursor = try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Audio.Media.DURATION} > 3000",
                null,
                null
            )
        } catch (_: SecurityException) {
            return@withContext emptyList()
        }

        cursor?.use { c ->
            val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else -1

            while (c.moveToNext()) {
                val rel = if (relCol >= 0) c.getString(relCol) else null
                val data = if (dataCol >= 0) c.getString(dataCol) else null
                val rawFolder = when {
                    !rel.isNullOrBlank() -> normalizeFolderPath(rel)
                    !data.isNullOrBlank() -> normalizeFolderPath(File(data).parent.orEmpty())
                    else -> ""
                }
                if (rawFolder.isNotEmpty()) {
                    folderCounts[rawFolder] = (folderCounts[rawFolder] ?: 0) + 1
                }
            }
        }

        folderCounts.entries
            .sortedByDescending { it.value }
            .map { (path, count) ->
                LocalAudioFolderInfo(
                    path = path,
                    displayName = path.ifBlank { "内部存储根目录" },
                    trackCount = count,
                    isSafUri = false
                )
            }
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val count = scanTracks(loadStarredIds()).size
            "本地媒体库可用，共 $count 首歌曲"
        }
    }

    override suspend fun getLibraryCounts(): Result<com.helium.musicplayer.core.model.LibraryCounts?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val all = ensureTracks()
                com.helium.musicplayer.core.model.LibraryCounts(
                    tracks = all.size,
                    albums = all.map { it.albumId ?: it.album }.distinct().size,
                    artists = all.map { it.artistId ?: it.artist }.distinct().size,
                    playlists = 0
                )
            }
        }

    override suspend fun getTracks(limit: Int, offset: Int): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val all = if (cachedTracks.isNotEmpty() && offset > 0) {
                    cachedTracks
                } else {
                    scanTracks(loadStarredIds())
                }
                if (offset >= all.size) emptyList()
                else all.subList(offset, (offset + limit).coerceAtMost(all.size))
            }
        }

    override suspend fun getAlbums(
        type: AlbumListType,
        size: Int,
        offset: Int
    ): Result<List<Album>> = withContext(Dispatchers.IO) {
        runCatching {
            val tracks = ensureTracks()
            val grouped = tracks
                .groupBy { it.albumId ?: it.album }
                .map { (albumKey, songs) ->
                    val first = songs.first()
                    Album(
                        id = "$sourceId:$albumKey",
                        sourceId = sourceId,
                        sourceType = sourceType,
                        sourceName = displayName,
                        remoteId = albumKey,
                        title = first.album,
                        artist = first.artist,
                        artistId = first.artistId,
                        year = songs.mapNotNull { it.year }.maxOrNull(),
                        songCount = songs.size,
                        durationMs = songs.sumOf { it.durationMs },
                        coverArtUrl = first.coverArtUrl,
                        coverArtKey = first.coverArtKey
                    )
                }

            val sorted = when (type) {
                AlbumListType.ALPHABETICAL -> grouped.sortedBy { it.title.lowercase() }
                AlbumListType.NEWEST -> grouped.sortedByDescending { it.year ?: 0 }
                AlbumListType.RANDOM -> grouped.shuffled()
                else -> grouped.sortedBy { it.title.lowercase() }
            }
            if (offset >= sorted.size) emptyList()
            else sorted.subList(offset, (offset + size).coerceAtMost(sorted.size))
        }
    }

    override suspend fun getAlbumTracks(album: Album): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            runCatching {
                ensureTracks()
                    .filter { (it.albumId ?: it.album) == album.remoteId }
                    .sortedWith(
                        compareBy<Track>(
                            { it.discNumber ?: 0 },
                            { it.trackNumber ?: Int.MAX_VALUE },
                            { it.title }
                        )
                    )
            }
        }

    override suspend fun getArtists(): Result<List<Artist>> = withContext(Dispatchers.IO) {
        runCatching {
            val tracks = ensureTracks()
            tracks
                .groupBy { it.artistId ?: it.artist }
                .map { (artistKey, songs) ->
                    val first = songs.first()
                    val albumCount = songs.map { it.albumId ?: it.album }.distinct().size
                    Artist(
                        id = "$sourceId:$artistKey",
                        sourceId = sourceId,
                        sourceType = sourceType,
                        sourceName = displayName,
                        remoteId = artistKey,
                        name = first.artist,
                        albumCount = albumCount,
                        coverArtUrl = first.coverArtUrl,
                        coverArtKey = first.coverArtKey
                    )
                }
                .sortedBy { it.name.lowercase() }
        }
    }

    override suspend fun getArtistAlbums(artist: Artist): Result<List<Album>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val tracks = ensureTracks().filter { (it.artistId ?: it.artist) == artist.remoteId }
                tracks
                    .groupBy { it.albumId ?: it.album }
                    .map { (albumKey, songs) ->
                        val first = songs.first()
                        Album(
                            id = "$sourceId:$albumKey",
                            sourceId = sourceId,
                            sourceType = sourceType,
                            sourceName = displayName,
                            remoteId = albumKey,
                            title = first.album,
                            artist = first.artist,
                            artistId = first.artistId,
                            year = songs.mapNotNull { it.year }.maxOrNull(),
                            songCount = songs.size,
                            durationMs = songs.sumOf { it.durationMs },
                            coverArtUrl = first.coverArtUrl,
                            coverArtKey = first.coverArtKey
                        )
                    }
                    .sortedByDescending { it.year ?: 0 }
            }
        }

    override suspend fun getPlaylists(): Result<List<Playlist>> = Result.success(emptyList())

    override suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>> =
        Result.success(emptyList())

    override suspend fun getStarredTracks(): Result<List<Track>> = withContext(Dispatchers.IO) {
        runCatching {
            val starredIds = loadStarredIds()
            ensureTracks().filter { it.id in starredIds }.map { it.copy(isStarred = true) }
        }
    }

    override suspend fun search(query: String): Result<SearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val q = query.trim().lowercase()
            if (q.isEmpty()) return@runCatching SearchResult()
            val tracks = ensureTracks().filter {
                it.title.lowercase().contains(q) ||
                    it.artist.lowercase().contains(q) ||
                    it.album.lowercase().contains(q)
            }
            val albums = getAlbums(size = 500).getOrDefault(emptyList()).filter {
                it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
            }
            val artists = getArtists().getOrDefault(emptyList()).filter {
                it.name.lowercase().contains(q)
            }
            SearchResult(tracks = tracks, albums = albums, artists = artists)
        }
    }

    override suspend fun getLyrics(track: Track): Result<Lyrics?> = withContext(Dispatchers.IO) {
        runCatching {
            val path = track.localFilePath ?: return@runCatching null
            if (path.startsWith("content://")) return@runCatching null
            val audioFile = File(path)
            // 1. Prefer sidecar .lrc file
            val lrcFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
            if (lrcFile.exists() && lrcFile.canRead()) {
                LrcParser.parse(lrcFile.readText())?.let { return@runCatching it }
            }
            // 2. Fallback to embedded FLAC Vorbis Comment or ID3v2 USLT lyrics
            val embedded = EmbeddedLyricsReader.readEmbeddedLyrics(audioFile)
            if (!embedded.isNullOrBlank()) {
                LrcParser.parse(embedded) ?: Lyrics(plainText = embedded)
            } else {
                null
            }
        }
    }

    override suspend fun setStarred(track: Track, starred: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (starred) {
                    memoryStarredIds.add(track.id)
                    cacheDao?.addLocalFavorite(LocalFavoriteEntity(track.id, System.currentTimeMillis()))
                } else {
                    memoryStarredIds.remove(track.id)
                    cacheDao?.removeLocalFavorite(track.id)
                }
                cachedTracks = cachedTracks.map {
                    if (it.id == track.id) it.copy(isStarred = starred) else it
                }
            }
        }

    private suspend fun ensureTracks(): List<Track> {
        val current = cachedTracks
        return if (current.isNotEmpty()) current else scanTracks(loadStarredIds())
    }

    @Suppress("DEPRECATION")
    private fun scanTracks(starredIds: Set<String>): List<Track> {
        val cfg = scanConfig
        val minDurationMs = (cfg.minDurationSec.coerceAtLeast(0)) * 1000L
        val tracks = mutableListOf<Track>()
        val seenNamesInMediaStore = mutableSetOf<String>()

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ARTIST_ID)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= $minDurationMs"
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        val cursor = try {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )
        } catch (_: SecurityException) {
            null
        }

        cursor?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val artistIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val trackCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val yearCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                c.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            } else -1
            val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                c.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else -1

            while (c.moveToNext()) {
                val filePath = if (dataCol >= 0) c.getString(dataCol) else null
                val relPath = if (relCol >= 0) c.getString(relCol) else null
                val folderPath = when {
                    !relPath.isNullOrBlank() -> normalizeFolderPath(relPath)
                    !filePath.isNullOrBlank() -> normalizeFolderPath(File(filePath).parent.orEmpty())
                    else -> ""
                }

                // Apply folder whitelist / blacklist rules
                if (!shouldIncludeFolder(folderPath, cfg)) continue

                val mediaId = c.getLong(idCol)
                val albumId = c.getLong(albumIdCol)
                val artistId = c.getLong(artistIdCol)
                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    mediaId
                )
                val coverUri = ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString()
                val suffix = filePath?.substringAfterLast('.', "")
                    ?.takeIf { it.length in 2..5 }
                    ?: c.getString(mimeCol)?.substringAfterLast('/')
                val rawTrackNum = c.getInt(trackCol)
                val discNum = if (rawTrackNum >= 1000) rawTrackNum / 1000 else null
                val trackNum = (rawTrackNum % 1000).takeIf { it > 0 }
                val bitRateKbps = if (bitrateCol >= 0) {
                    (c.getInt(bitrateCol) / 1000).takeIf { it > 0 }
                } else null

                val remoteId = mediaId.toString()
                val fullId = "$sourceId:$remoteId"
                filePath?.let { seenNamesInMediaStore += File(it).name.lowercase() }

                tracks += Track(
                    id = fullId,
                    sourceId = sourceId,
                    sourceType = sourceType,
                    sourceName = displayName,
                    remoteId = remoteId,
                    title = c.getString(titleCol).orEmpty().ifBlank { "未知曲目" },
                    artist = c.getString(artistCol).orEmpty()
                        .takeUnless { it == "<unknown>" || it.isBlank() } ?: "未知艺术家",
                    album = c.getString(albumCol).orEmpty()
                        .takeUnless { it == "<unknown>" || it.isBlank() } ?: "未知专辑",
                    albumId = albumId.toString(),
                    artistId = artistId.toString(),
                    durationMs = c.getLong(durationCol),
                    trackNumber = trackNum,
                    discNumber = discNum,
                    year = c.getInt(yearCol).takeIf { it > 0 },
                    bitRateKbps = bitRateKbps,
                    suffix = suffix,
                    streamUrl = contentUri.toString(),
                    coverArtUrl = coverUri,
                    coverArtKey = albumId.toString(),
                    isStarred = fullId in starredIds,
                    localFilePath = filePath
                )
            }
        }

        // Also scan any explicitly added SAF tree URIs (supports .nomedia folders & SD cards)
        val safTrees = if (cfg.mode == LocalScanMode.INCLUDE_ONLY) {
            cfg.includedFolders.filter { it.startsWith("content://") }
        } else {
            emptyList()
        }
        for (treeUriStr in safTrees) {
            val safTracks = scanSafTree(treeUriStr, minDurationMs, starredIds, seenNamesInMediaStore)
            tracks += safTracks
        }

        cachedTracks = tracks.distinctBy { it.id }
        return cachedTracks
    }

    private fun shouldIncludeFolder(folderPath: String, cfg: LocalScanConfig): Boolean {
        return when (cfg.mode) {
            LocalScanMode.ALL -> true
            LocalScanMode.INCLUDE_ONLY -> {
                if (cfg.includedFolders.isEmpty()) true
                else cfg.includedFolders.any { rule -> folderMatchesRule(folderPath, rule) }
            }
            LocalScanMode.EXCLUDE -> {
                if (cfg.excludedFolders.isEmpty()) true
                else cfg.excludedFolders.none { rule -> folderMatchesRule(folderPath, rule) }
            }
        }
    }

    private fun scanSafTree(
        treeUriString: String,
        minDurationMs: Long,
        starredIds: Set<String>,
        alreadyIndexedNames: MutableSet<String>
    ): List<Track> {
        val results = mutableListOf<Track>()
        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrNull() ?: return results
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return results

        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootDocId to 0)
        val visited = mutableSetOf<String>()

        while (queue.isNotEmpty() && results.size < 400) {
            val (docId, depth) = queue.removeFirst()
            if (!visited.add(docId)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val cursor = runCatching {
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null,
                    null,
                    null
                )
            }.getOrNull() ?: continue

            cursor.use { c ->
                val idCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (c.moveToNext()) {
                    val childId = if (idCol >= 0) c.getString(idCol) else continue
                    val displayName = if (nameCol >= 0) c.getString(nameCol).orEmpty() else ""
                    val mime = if (mimeCol >= 0) c.getString(mimeCol).orEmpty() else ""
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (depth < 4) queue.add(childId to depth + 1)
                        continue
                    }
                    val ext = displayName.substringAfterLast('.', "").lowercase()
                    if (!mime.startsWith("audio/") && ext !in AUDIO_EXTS) continue
                    if (displayName.lowercase() in alreadyIndexedNames) continue

                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    val meta = readSafMetadata(docUri, displayName)
                    if (meta.durationMs > 0L && meta.durationMs < minDurationMs) continue

                    val remoteId = "saf_${childId.hashCode()}"
                    val fullId = "$sourceId:$remoteId"
                    alreadyIndexedNames += displayName.lowercase()
                    results += Track(
                        id = fullId,
                        sourceId = sourceId,
                        sourceType = sourceType,
                        sourceName = this.displayName,
                        remoteId = remoteId,
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        albumId = meta.album,
                        artistId = meta.artist,
                        durationMs = meta.durationMs,
                        bitRateKbps = meta.bitRateKbps,
                        suffix = ext.takeIf { it.length in 2..5 },
                        streamUrl = docUri.toString(),
                        coverArtUrl = null,
                        coverArtKey = null,
                        isStarred = fullId in starredIds,
                        localFilePath = docUri.toString()
                    )
                }
            }
        }
        return results
    }

    private data class SafMeta(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
        val bitRateKbps: Int?
    )

    private fun readSafMetadata(docUri: Uri, fileName: String): SafMeta {
        val stem = fileName.substringBeforeLast('.').ifBlank { "未知曲目" }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, docUri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: stem
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "未知艺术家"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() } ?: "本地目录"
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()?.let { it / 1000 }?.takeIf { it > 0 }
            SafMeta(title, artist, album, durationMs, bitrateKbps)
        } catch (_: Throwable) {
            SafMeta(stem, "未知艺术家", "本地目录", 0L, null)
        } finally {
            runCatching { retriever.release() }
        }
    }
}
