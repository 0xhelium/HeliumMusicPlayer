package com.helium.musicplayer.source.navidrome

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.NetworkQualityMonitor
import com.helium.musicplayer.source.MusicSource
import com.helium.musicplayer.source.local.LrcParser
import okhttp3.OkHttpClient

class NavidromeMusicSource(
    val config: ServerConfig,
    httpClient: OkHttpClient,
    networkMonitor: NetworkQualityMonitor? = null
) : MusicSource {

    private val api = SubsonicApiClient(
        config = config,
        httpClient = httpClient,
        networkMonitor = networkMonitor
    )

    override val sourceId: String = config.id
    override val sourceType: SourceType = SourceType.NAVIDROME
    override val displayName: String = config.name.ifBlank { "Navidrome" }
    override val supportsPlaylistWrite: Boolean = true

    override suspend fun testConnection(): Result<String> = runCatching {
        val resp = api.ping()
        val serverInfo = buildString {
            append(resp.type ?: "Subsonic")
            if (!resp.serverVersion.isNullOrBlank()) {
                append(" ")
                append(resp.serverVersion)
            }
            if (resp.openSubsonic == true) {
                append(" (OpenSubsonic)")
            }
        }
        "连接成功：$serverInfo"
    }

    override suspend fun getLibraryCounts(): Result<com.helium.musicplayer.core.model.LibraryCounts?> =
        runCatching {
            val restCounts = runCatching { api.fetchNavidromeRestCounts() }.getOrNull()
            val scanCount = if ((restCounts?.tracks ?: 0) > 0) {
                null
            } else {
                runCatching { api.getScanStatus()?.count }.getOrNull()
            }
            val exactTracks = when {
                (restCounts?.tracks ?: 0) > 0 -> restCounts!!.tracks!!
                (scanCount ?: 0) > 0 -> scanCount!!
                else -> {
                    val probed = runCatching { api.estimateTrackCountViaSearch3() }.getOrDefault(0)
                    if (probed > 0) probed
                    else runCatching { api.getGenres().sumOf { it.songCount } }.getOrDefault(0)
                }
            }

            val artists = if ((restCounts?.artists ?: 0) > 0 && (restCounts?.albums ?: 0) > 0) {
                emptyList()
            } else {
                runCatching { api.getArtists() }.getOrDefault(emptyList())
            }
            val playlists = if ((restCounts?.playlists ?: 0) > 0) {
                emptyList()
            } else {
                runCatching { api.getPlaylists() }.getOrDefault(emptyList())
            }

            val exactAlbums = when {
                (restCounts?.albums ?: 0) > 0 -> restCounts!!.albums!!
                artists.sumOf { it.albumCount } > 0 -> artists.sumOf { it.albumCount }
                else -> runCatching {
                    api.getAlbumList2(type = AlbumListType.ALPHABETICAL, size = 500).size
                }.getOrDefault(0)
            }
            val exactArtists = restCounts?.artists?.takeIf { it > 0 } ?: artists.size
            val exactPlaylists = restCounts?.playlists?.takeIf { it > 0 } ?: playlists.size

            com.helium.musicplayer.core.model.LibraryCounts(
                tracks = exactTracks,
                albums = exactAlbums,
                artists = exactArtists,
                playlists = exactPlaylists
            )
        }

    override suspend fun getTracks(limit: Int, offset: Int): Result<List<Track>> = runCatching {
        if (offset > 0) {
            val songs = api.search3(
                query = "",
                artistCount = 0,
                albumCount = 0,
                songCount = limit,
                songOffset = offset
            ).song
            songs.map { it.toTrack() }
        } else {
            val searchRes = runCatching {
                api.search3(
                    query = "",
                    artistCount = 0,
                    albumCount = 0,
                    songCount = limit,
                    songOffset = 0
                ).song
            }
            val songs = searchRes.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: runCatching { api.getRandomSongs(size = limit.coerceAtMost(500)) }
                    .getOrElse { fallbackErr ->
                        throw searchRes.exceptionOrNull() ?: fallbackErr
                    }
            songs.map { it.toTrack() }
        }
    }

    override suspend fun getAlbums(
        type: AlbumListType,
        size: Int,
        offset: Int
    ): Result<List<Album>> = runCatching {
        api.getAlbumList2(type = type, size = size, offset = offset).map { it.toAlbum() }
    }

    override suspend fun getAlbumTracks(album: Album): Result<List<Track>> = runCatching {
        val detail = api.getAlbum(album.remoteId)
        detail?.song.orEmpty().map { it.toTrack() }
    }

    override suspend fun getArtists(): Result<List<Artist>> = runCatching {
        api.getArtists().map { it.toArtist() }
    }

    override suspend fun getArtistAlbums(artist: Artist): Result<List<Album>> = runCatching {
        val detail = api.getArtist(artist.remoteId)
        detail?.album.orEmpty().map { it.toAlbum() }
    }

    override suspend fun getPlaylists(): Result<List<Playlist>> = runCatching {
        api.getPlaylists().map { it.toPlaylist() }
    }

    override suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>> = runCatching {
        val detail = api.getPlaylist(playlist.remoteId)
        detail?.entry.orEmpty().map { it.toTrack() }
    }

    override suspend fun getStarredTracks(): Result<List<Track>> = runCatching {
        api.getStarred2().song.map { it.toTrack().copy(isStarred = true) }
    }

    override suspend fun search(query: String): Result<SearchResult> = runCatching {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@runCatching SearchResult()
        val res = api.search3(query = trimmed, artistCount = 20, albumCount = 30, songCount = 80)
        SearchResult(
            tracks = res.song.map { it.toTrack() },
            albums = res.album.map { it.toAlbum() },
            artists = res.artist.map { it.toArtist() }
        )
    }

    override suspend fun getLyrics(track: Track): Result<Lyrics?> = runCatching {
        val structured = runCatching { api.getLyricsBySongId(track.remoteId) }
            .getOrDefault(emptyList())
        val syncedCandidate = structured.firstOrNull { it.synced && it.line.isNotEmpty() }
        if (syncedCandidate != null) {
            val rawLines = syncedCandidate.line.mapNotNull { line ->
                val start = line.start ?: return@mapNotNull null
                val text = line.value.trim()
                if (text.isEmpty()) null
                else (start - syncedCandidate.offset).coerceAtLeast(0L) to text
            }.sortedBy { it.first }

            // Merge same-timestamp lines into primary + bilingual secondary text
            val merged = mutableListOf<LyricLine>()
            for ((ts, text) in rawLines) {
                val prev = merged.lastOrNull()
                if (prev != null && kotlin.math.abs(prev.timestampMs - ts) <= 30L && prev.secondaryText == null && prev.text != text) {
                    merged[merged.lastIndex] = prev.copy(secondaryText = text)
                } else {
                    merged += LyricLine(timestampMs = ts, text = text)
                }
            }
            if (merged.isNotEmpty()) {
                return@runCatching Lyrics(syncedLines = merged)
            }
        }

        val unsyncedCandidate = structured.firstOrNull { it.line.isNotEmpty() }
        if (unsyncedCandidate != null) {
            val text = unsyncedCandidate.line.joinToString("\n") { it.value }.trim()
            if (text.isNotEmpty()) {
                return@runCatching LrcParser.parse(text) ?: Lyrics(plainText = text)
            }
        }

        val plain = runCatching { api.getPlainLyrics(track.artist, track.title) }.getOrNull()
        val raw = plain?.value?.trim()
        if (!raw.isNullOrBlank()) {
            LrcParser.parse(raw) ?: Lyrics(plainText = raw)
        } else {
            null
        }
    }

    override suspend fun getSimilarTracks(track: Track, count: Int): Result<List<Track>> = runCatching {
        val similar = runCatching { api.getSimilarSongs2(track.remoteId, count) }
            .getOrDefault(emptyList())
        val songs = similar.ifEmpty {
            api.getRandomSongs(size = count.coerceIn(5, 30))
        }
        songs.map { it.toTrack() }.filterNot { it.id == track.id }
    }

    override suspend fun setStarred(track: Track, starred: Boolean): Result<Unit> = runCatching {
        if (starred) api.star(track.remoteId) else api.unstar(track.remoteId)
    }

    override suspend fun scrobble(track: Track, submission: Boolean): Result<Unit> = runCatching {
        api.scrobble(songId = track.remoteId, submission = submission)
    }

    override suspend fun createPlaylist(
        name: String,
        initialTrackIds: List<String>
    ): Result<Playlist?> = runCatching {
        api.createPlaylist(name = name, songIds = initialTrackIds)?.toPlaylist()
    }

    override suspend fun addTracksToPlaylist(
        playlistId: String,
        remoteTrackIds: List<String>
    ): Result<Unit> = runCatching {
        api.updatePlaylist(playlistId = playlistId, songIdsToAdd = remoteTrackIds)
    }

    override suspend fun removeTrackFromPlaylist(
        playlistId: String,
        songIndex: Int
    ): Result<Unit> = runCatching {
        api.updatePlaylist(playlistId = playlistId, songIndexesToRemove = listOf(songIndex))
    }

    override suspend fun renamePlaylist(playlistId: String, newName: String): Result<Unit> =
        runCatching {
            api.updatePlaylist(playlistId = playlistId, newName = newName)
        }

    override suspend fun deletePlaylist(playlistId: String): Result<Unit> = runCatching {
        api.deletePlaylist(playlistId)
    }

    private fun SongDto.toTrack(): Track {
        val coverKey = coverArt ?: albumId ?: id
        return Track(
            id = "$sourceId:$id",
            sourceId = sourceId,
            sourceType = sourceType,
            sourceName = displayName,
            remoteId = id,
            title = title,
            artist = artist,
            album = album,
            albumId = albumId,
            artistId = artistId,
            durationMs = duration * 1000L,
            trackNumber = track,
            discNumber = discNumber,
            year = year,
            genre = genre,
            bitRateKbps = bitRate,
            sampleRateHz = samplingRate,
            bitDepth = bitDepth,
            suffix = suffix,
            streamUrl = api.buildStreamUrl(id),
            coverArtUrl = api.buildCoverArtUrl(coverKey, 512),
            coverArtKey = coverKey,
            isStarred = !starred.isNullOrBlank(),
            replayGainTrackDb = replayGain?.trackGain,
            replayGainAlbumDb = replayGain?.albumGain,
            replayGainPeak = replayGain?.trackPeak ?: replayGain?.albumPeak,
            playCount = playCount ?: 0,
            lastPlayedMs = parseIsoEpochMs(played),
            createdMs = parseIsoEpochMs(created)
        )
    }

    private fun parseIsoEpochMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        return runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
    }

    private fun AlbumDto.toAlbum(): Album {
        val coverKey = coverArt ?: id
        return Album(
            id = "$sourceId:$id",
            sourceId = sourceId,
            sourceType = sourceType,
            sourceName = displayName,
            remoteId = id,
            title = name.ifBlank { title.orEmpty().ifBlank { "未知专辑" } },
            artist = artist,
            artistId = artistId,
            year = year,
            songCount = songCount,
            durationMs = duration * 1000L,
            coverArtUrl = api.buildCoverArtUrl(coverKey, 512),
            coverArtKey = coverKey
        )
    }

    private fun ArtistDto.toArtist(): Artist {
        return Artist(
            id = "$sourceId:$id",
            sourceId = sourceId,
            sourceType = sourceType,
            sourceName = displayName,
            remoteId = id,
            name = name,
            albumCount = albumCount,
            coverArtUrl = api.buildCoverArtUrl(coverArt, 300),
            coverArtKey = coverArt
        )
    }

    private fun PlaylistDto.toPlaylist(): Playlist {
        return Playlist(
            id = "$sourceId:$id",
            sourceId = sourceId,
            sourceType = sourceType,
            sourceName = displayName,
            remoteId = id,
            name = name.ifBlank { "未命名歌单" },
            songCount = songCount,
            durationMs = duration * 1000L,
            coverArtUrl = api.buildCoverArtUrl(coverArt ?: id, 512),
            coverArtKey = coverArt ?: id,
            comment = comment
        )
    }
}
