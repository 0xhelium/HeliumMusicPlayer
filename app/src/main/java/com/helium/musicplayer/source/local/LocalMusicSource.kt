package com.helium.musicplayer.source.local

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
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

class LocalMusicSource(
    private val context: Context,
    private val cacheDao: LibraryCacheDao? = null
) : MusicSource {

    companion object {
        const val SOURCE_ID = "local"
        private val ALBUM_ART_URI: Uri = Uri.parse("content://media/external/audio/albumart")
    }

    override val sourceId: String = SOURCE_ID
    override val sourceType: SourceType = SourceType.LOCAL
    override val displayName: String = "本地音乐"

    @Volatile
    private var cachedTracks: List<Track> = emptyList()

    private val memoryStarredIds = mutableSetOf<String>()

    fun clearCache() {
        cachedTracks = emptyList()
    }

    private suspend fun loadStarredIds(): Set<String> {
        val dao = cacheDao ?: return memoryStarredIds
        return runCatching { dao.getAllLocalFavoriteIds().toSet() }
            .getOrDefault(memoryStarredIds)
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
        val tracks = mutableListOf<Track>()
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 5000"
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
            return emptyList()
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
            val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                c.getColumnIndex(MediaStore.Audio.Media.BITRATE)
            } else -1

            while (c.moveToNext()) {
                val mediaId = c.getLong(idCol)
                val albumId = c.getLong(albumIdCol)
                val artistId = c.getLong(artistIdCol)
                val contentUri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    mediaId
                )
                val coverUri = ContentUris.withAppendedId(ALBUM_ART_URI, albumId).toString()
                val filePath = if (dataCol >= 0) c.getString(dataCol) else null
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

        cachedTracks = tracks
        return tracks
    }
}
