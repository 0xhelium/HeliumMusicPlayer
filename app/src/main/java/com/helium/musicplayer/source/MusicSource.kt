package com.helium.musicplayer.source

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track

/**
 * Unified abstraction for local and remote music libraries (Local MediaStore,
 * Navidrome/OpenSubsonic, Jellyfin, WebDAV, etc.).
 */
interface MusicSource {
    val sourceId: String
    val sourceType: SourceType
    val displayName: String
    val supportsPlaylistWrite: Boolean get() = false

    suspend fun testConnection(): Result<String>

    suspend fun getLibraryCounts(): Result<com.helium.musicplayer.core.model.LibraryCounts?> =
        Result.success(null)

    suspend fun getTracks(limit: Int = 500, offset: Int = 0): Result<List<Track>>

    suspend fun getAlbums(
        type: AlbumListType = AlbumListType.RECENT,
        size: Int = 60,
        offset: Int = 0
    ): Result<List<Album>>

    suspend fun getAlbumTracks(album: Album): Result<List<Track>>

    suspend fun getArtists(): Result<List<Artist>>

    suspend fun getArtistAlbums(artist: Artist): Result<List<Album>>

    suspend fun getPlaylists(): Result<List<Playlist>>

    suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>>

    suspend fun getStarredTracks(): Result<List<Track>>

    suspend fun search(query: String): Result<SearchResult>

    suspend fun getLyrics(track: Track): Result<Lyrics?>

    suspend fun getSimilarTracks(track: Track, count: Int = 12): Result<List<Track>> =
        Result.success(emptyList())

    suspend fun setStarred(track: Track, starred: Boolean): Result<Unit>

    suspend fun scrobble(track: Track, submission: Boolean): Result<Unit> = Result.success(Unit)

    suspend fun createPlaylist(name: String, initialTrackIds: List<String> = emptyList()): Result<Playlist?> =
        Result.failure(UnsupportedOperationException("该音乐源暂不支持新建歌单"))

    suspend fun addTracksToPlaylist(playlistId: String, remoteTrackIds: List<String>): Result<Unit> =
        Result.failure(UnsupportedOperationException("该音乐源暂不支持编辑歌单"))

    suspend fun removeTrackFromPlaylist(playlistId: String, songIndex: Int): Result<Unit> =
        Result.failure(UnsupportedOperationException("该音乐源暂不支持编辑歌单"))

    suspend fun renamePlaylist(playlistId: String, newName: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("该音乐源暂不支持重命名歌单"))

    suspend fun deletePlaylist(playlistId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("该音乐源暂不支持删除歌单"))
}
