package com.helium.musicplayer.data

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SearchResult
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.source.MusicSource
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryRepositoryTest {

    private class FakeMusicSource(
        override val sourceId: String,
        override val sourceType: SourceType,
        override val displayName: String,
        private val tracks: List<Track>
    ) : MusicSource {
        override suspend fun testConnection(): Result<String> = Result.success("ok")
        override suspend fun getTracks(limit: Int, offset: Int): Result<List<Track>> = Result.success(tracks)
        override suspend fun getAlbums(type: AlbumListType, size: Int, offset: Int): Result<List<Album>> = Result.success(emptyList())
        override suspend fun getAlbumTracks(album: Album): Result<List<Track>> = Result.success(emptyList())
        override suspend fun getArtists(): Result<List<Artist>> = Result.success(emptyList())
        override suspend fun getArtistAlbums(artist: Artist): Result<List<Album>> = Result.success(emptyList())
        override suspend fun getPlaylists(): Result<List<Playlist>> = Result.success(emptyList())
        override suspend fun getPlaylistTracks(playlist: Playlist): Result<List<Track>> = Result.success(emptyList())
        override suspend fun getStarredTracks(): Result<List<Track>> = Result.success(tracks.filter { it.isStarred })
        override suspend fun search(query: String): Result<SearchResult> =
            Result.success(SearchResult(tracks = tracks.filter { it.title.contains(query, ignoreCase = true) }))
        override suspend fun getLyrics(track: Track): Result<Lyrics?> = Result.success(null)
        override suspend fun setStarred(track: Track, starred: Boolean): Result<Unit> = Result.success(Unit)
    }

    @Test
    fun `loadLibrary aggregates local and Navidrome tracks and respects source filter`() = runTest {
        val localTrack = Track(
            id = "local:1",
            sourceId = "local",
            sourceType = SourceType.LOCAL,
            sourceName = "本地音乐",
            remoteId = "1",
            title = "Local Song",
            artist = "A",
            album = "Local Album",
            streamUrl = "content://local/1"
        )
        val remoteTrack = Track(
            id = "nd1:10",
            sourceId = "nd1",
            sourceType = SourceType.NAVIDROME,
            sourceName = "Home NAS",
            remoteId = "10",
            title = "Remote Song",
            artist = "B",
            album = "Remote Album",
            streamUrl = "https://nas/stream/10"
        )

        val localSource = FakeMusicSource("local", SourceType.LOCAL, "本地音乐", listOf(localTrack))
        val repo = LibraryRepository(
            localSource = localSource,
            httpClient = OkHttpClient(),
            remoteSourceFactory = { cfg ->
                FakeMusicSource(cfg.id, SourceType.NAVIDROME, cfg.name, listOf(remoteTrack))
            }
        )
        val server = ServerConfig(
            id = "nd1",
            name = "Home NAS",
            baseUrl = "https://nas.example.com",
            username = "u",
            password = "p"
        )

        val all = repo.loadLibrary(
            servers = listOf(server),
            localEnabled = true,
            sourceFilter = AppPreferences.SOURCE_FILTER_ALL
        )
        assertEquals(2, all.tracks.size)

        val onlyRemote = repo.loadLibrary(
            servers = listOf(server),
            localEnabled = true,
            sourceFilter = "nd1"
        )
        assertEquals(1, onlyRemote.tracks.size)
        assertEquals("Remote Song", onlyRemote.tracks[0].title)

        val searchAll = repo.search("Song", listOf(server), true, AppPreferences.SOURCE_FILTER_ALL)
        assertEquals(2, searchAll.tracks.size)
    }

    @Test
    fun `loadMoreTracks preserves failed source offset and hasMore instead of truncating`() = runTest {
        val fullPage = (1..LibraryRepository.TRACK_PAGE_SIZE).map { idx ->
            Track(
                id = "ok:$idx",
                sourceId = "ok",
                sourceType = SourceType.NAVIDROME,
                sourceName = "OK Server",
                remoteId = "$idx",
                title = "Song $idx",
                artist = "Artist",
                album = "Album",
                streamUrl = "https://ok/stream/$idx"
            )
        }
        val failingSource = object : MusicSource {
            override val sourceId = "fail"
            override val sourceType = SourceType.NAVIDROME
            override val displayName = "Fail Server"
            override suspend fun testConnection() = Result.success("ok")
            override suspend fun getTracks(limit: Int, offset: Int) = Result.failure<List<Track>>(RuntimeException("network drop"))
            override suspend fun getAlbums(type: AlbumListType, size: Int, offset: Int) = Result.success(emptyList<Album>())
            override suspend fun getAlbumTracks(album: Album) = Result.success(emptyList<Track>())
            override suspend fun getArtists() = Result.success(emptyList<Artist>())
            override suspend fun getArtistAlbums(artist: Artist) = Result.success(emptyList<Album>())
            override suspend fun getPlaylists() = Result.success(emptyList<Playlist>())
            override suspend fun getPlaylistTracks(playlist: Playlist) = Result.success(emptyList<Track>())
            override suspend fun getStarredTracks() = Result.success(emptyList<Track>())
            override suspend fun search(query: String) = Result.success(SearchResult())
            override suspend fun getLyrics(track: Track) = Result.success(null)
            override suspend fun setStarred(track: Track, starred: Boolean) = Result.success(Unit)
        }

        val repo = LibraryRepository(
            localSource = FakeMusicSource("local", SourceType.LOCAL, "本地音乐", emptyList()),
            httpClient = OkHttpClient(),
            remoteSourceFactory = { cfg ->
                if (cfg.id == "fail") failingSource
                else FakeMusicSource(cfg.id, SourceType.NAVIDROME, cfg.name, fullPage)
            }
        )
        val servers = listOf(
            ServerConfig(id = "ok", name = "OK", baseUrl = "https://ok", username = "u", password = "p"),
            ServerConfig(id = "fail", name = "Fail", baseUrl = "https://fail", username = "u", password = "p")
        )

        val page = repo.loadMoreTracks(
            servers = servers,
            localEnabled = false,
            sourceFilter = AppPreferences.SOURCE_FILTER_ALL,
            offset = 500,
            offsetsBySource = mapOf("ok" to 500, "fail" to 500)
        )
        assertEquals(LibraryRepository.TRACK_PAGE_SIZE, page.items.size)
        assertEquals(true, page.hasMore)
        assertEquals(1, page.errors.size)
        // OK server advanced to 1000; failing server stays at 500 so its page is never skipped
        assertEquals(1000, page.nextOffsetsBySource["ok"])
        assertEquals(500, page.nextOffsetsBySource["fail"])
    }
}
