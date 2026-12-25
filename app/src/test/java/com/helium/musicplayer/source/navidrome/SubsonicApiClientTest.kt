package com.helium.musicplayer.source.navidrome

import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.ServerConfig
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SubsonicApiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var config: ServerConfig
    private lateinit var source: NavidromeMusicSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        config = ServerConfig(
            id = "nd_test",
            name = "Test Navidrome",
            baseUrl = server.url("/").toString(),
            username = "helium",
            password = "password123",
            maxBitRateKbps = 0
        )
        source = NavidromeMusicSource(config, OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `testConnection parses OpenSubsonic Navidrome ping response`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "subsonic-response": {
                    "status": "ok",
                    "version": "1.16.1",
                    "type": "navidrome",
                    "serverVersion": "0.54.0",
                    "openSubsonic": true
                  }
                }
                """.trimIndent()
            )
        )

        val res = source.testConnection()
        assertTrue(res.isSuccess)
        assertTrue(res.getOrThrow().contains("navidrome 0.54.0 (OpenSubsonic)"))
        val req = server.takeRequest()
        assertTrue(req.path!!.startsWith("/rest/ping.view?"))
    }

    @Test
    fun `getAlbums and getTracks map metadata, stream URL, and stable coverArt URL`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "subsonic-response": {
                    "status": "ok",
                    "albumList2": {
                      "album": [
                        {
                          "id": "al-1",
                          "name": "Discovery",
                          "artist": "Daft Punk",
                          "artistId": "ar-1",
                          "coverArt": "al-1",
                          "songCount": 14,
                          "duration": 3654,
                          "year": 2001
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val albums = source.getAlbums(AlbumListType.NEWEST).getOrThrow()
        assertEquals(1, albums.size)
        assertEquals("Discovery", albums[0].title)
        assertEquals("nd_test:al-1", albums[0].id)
        assertTrue(albums[0].coverArtUrl!!.contains("/rest/getCoverArt.view?"))

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "subsonic-response": {
                    "status": "ok",
                    "searchResult3": {
                      "song": [
                        {
                          "id": "tr-1",
                          "title": "One More Time",
                          "artist": "Daft Punk",
                          "album": "Discovery",
                          "albumId": "al-1",
                          "duration": 320,
                          "bitRate": 1024,
                          "suffix": "flac",
                          "starred": "2026-01-01T00:00:00Z"
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val tracks = source.getTracks().getOrThrow()
        assertEquals(1, tracks.size)
        val track = tracks[0]
        assertEquals("One More Time", track.title)
        assertEquals(320_000L, track.durationMs)
        assertEquals("FLAC · 1024k", track.qualityBadge)
        assertTrue(track.isStarred)
        assertTrue(track.streamUrl.contains("/rest/stream.view?"))
        assertTrue(track.streamUrl.contains("format=raw"))
    }

    @Test
    fun `getLyrics parses OpenSubsonic structured synced lyrics`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "subsonic-response": {
                    "status": "ok",
                    "lyricsList": {
                      "structuredLyrics": [
                        {
                          "synced": true,
                          "offset": 0,
                          "line": [
                            { "start": 1000, "value": "First line" },
                            { "start": 5200, "value": "Second line" }
                          ]
                        }
                      ]
                    }
                  }
                }
                """.trimIndent()
            )
        )

        val dummyTrack = com.helium.musicplayer.core.model.Track(
            id = "nd_test:tr-1",
            sourceId = "nd_test",
            sourceType = com.helium.musicplayer.core.model.SourceType.NAVIDROME,
            sourceName = "Test Navidrome",
            remoteId = "tr-1",
            title = "Song",
            artist = "Artist",
            album = "Album",
            streamUrl = "http://localhost/stream"
        )
        val lyrics = source.getLyrics(dummyTrack).getOrThrow()
        assertEquals(2, lyrics?.syncedLines?.size)
        assertEquals(1000L, lyrics?.syncedLines?.get(0)?.timestampMs)
        assertEquals("Second line", lyrics?.syncedLines?.get(1)?.text)
    }

    @Test
    fun `failed subsonic status returns failure result`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "subsonic-response": {
                    "status": "failed",
                    "error": { "code": 40, "message": "Wrong username or password" }
                  }
                }
                """.trimIndent()
            )
        )

        val res = source.testConnection()
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull() is SubsonicApiException)
    }

    @Test
    fun `playlist CRUD hits createPlaylist, updatePlaylist, and deletePlaylist endpoints`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"subsonic-response":{"status":"ok","playlist":{"id":"pl-9","name":"Chill","songCount":1,"duration":200}}}"""
            )
        )
        server.enqueue(MockResponse().setBody("""{"subsonic-response":{"status":"ok"}}"""))
        server.enqueue(MockResponse().setBody("""{"subsonic-response":{"status":"ok"}}"""))

        val created = source.createPlaylist("Chill", listOf("tr-1")).getOrThrow()
        assertEquals("Chill", created?.name)
        assertEquals("pl-9", created?.remoteId)

        assertTrue(source.addTracksToPlaylist("pl-9", listOf("tr-2")).isSuccess)
        assertTrue(source.deletePlaylist("pl-9").isSuccess)

        assertTrue(server.takeRequest().path!!.contains("/rest/createPlaylist.view"))
        assertTrue(server.takeRequest().path!!.contains("/rest/updatePlaylist.view"))
        assertTrue(server.takeRequest().path!!.contains("/rest/deletePlaylist.view"))
    }

    @Test
    fun `getLibraryCounts fetches exact Navidrome track, album, artist, and playlist totals`() = runTest {
        // Non-Navidrome Subsonic servers return 404 on /auth/login and fall back to getScanStatus
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(
            MockResponse().setBody(
                """{"subsonic-response":{"status":"ok","scanStatus":{"scanning":false,"count":601,"folderCount":213}}}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"subsonic-response":{"status":"ok","artists":{"index":[{"name":"J","artist":[{"id":"a1","name":"Jay","albumCount":15},{"id":"a2","name":"JJ","albumCount":10}]}]}}}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"subsonic-response":{"status":"ok","playlists":{"playlist":[{"id":"p1","name":"Favs","songCount":30}]}}}"""
            )
        )

        val counts = source.getLibraryCounts().getOrThrow()!!
        assertEquals(601, counts.tracks)
        assertEquals(25, counts.albums)
        assertEquals(2, counts.artists)
        assertEquals(1, counts.playlists)
    }
}
