package com.helium.musicplayer.source.navidrome

import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class NavidromeCountsTest {

    @Test
    fun getLibraryCounts_readsExactLargeCountsFromNavidromeRestHeaders() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/auth/login" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"token":"jwt-test-token","username":"alice"}""")

                    path.startsWith("/api/song") -> {
                        if (request.getHeader("x-nd-authorization") == "Bearer jwt-test-token") {
                            MockResponse()
                                .setResponseCode(200)
                                .addHeader("X-Total-Count", "18420")
                                .setBody("""[{"id":"1"}]""")
                        } else {
                            MockResponse().setResponseCode(401)
                        }
                    }

                    path.startsWith("/api/album") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("X-Total-Count", "1520")
                        .setBody("""[]""")

                    path.startsWith("/api/artist") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("X-Total-Count", "640")
                        .setBody("""[]""")

                    path.startsWith("/api/playlist") -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("X-Total-Count", "28")
                        .setBody("""[]""")

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val cfg = ServerConfig(
                id = "nav-large",
                name = "Large Navidrome",
                type = SourceType.NAVIDROME,
                baseUrl = server.url("/").toString().trimEnd('/'),
                username = "alice",
                password = "secret"
            )
            val source = NavidromeMusicSource(cfg, OkHttpClient())
            val counts = source.getLibraryCounts().getOrNull()
            assertNotNull(counts)
            assertEquals(18420, counts!!.tracks)
            assertEquals(1520, counts.albums)
            assertEquals(640, counts.artists)
            assertEquals(28, counts.playlists)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getLibraryCounts_fallsBackToSearch3BinarySearchBeyond5000() = runBlocking {
        val totalTracks = 6234
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/rest/getScanStatus") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"subsonic-response":{"status":"ok","scanStatus":{"scanning":false}}}""")

                    path.startsWith("/rest/search3") -> {
                        val offset = request.requestUrl?.queryParameter("songOffset")?.toIntOrNull() ?: 0
                        val songJson = if (offset in 0 until totalTracks) {
                            """[{"id":"s$offset","title":"Track $offset"}]"""
                        } else {
                            """[]"""
                        }
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""{"subsonic-response":{"status":"ok","searchResult3":{"song":$songJson}}}""")
                    }

                    path.startsWith("/rest/getArtists") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"subsonic-response":{"status":"ok","artists":{"index":[{"name":"A","artist":[{"id":"a1","name":"Artist 1","albumCount":310}]}]}}}""")

                    path.startsWith("/rest/getPlaylists") -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"subsonic-response":{"status":"ok","playlists":{"playlist":[{"id":"p1","name":"Mix"}]}}}""")

                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val cfg = ServerConfig(
                id = "nav-subsonic",
                name = "Subsonic Only",
                type = SourceType.NAVIDROME,
                baseUrl = server.url("/").toString().trimEnd('/'),
                username = "bob",
                password = "pw"
            )
            val source = NavidromeMusicSource(cfg, OkHttpClient())
            val counts = source.getLibraryCounts().getOrNull()
            assertNotNull(counts)
            assertEquals(totalTracks, counts!!.tracks)
            assertEquals(310, counts.albums)
            assertEquals(1, counts.artists)
            assertEquals(1, counts.playlists)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun getTracks_propagatesFailureWhenPaginatedSearch3Fails() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(503).setBody("Service Unavailable"))
        server.start()
        try {
            val cfg = ServerConfig(
                id = "nav-err",
                name = "Err Navidrome",
                type = SourceType.NAVIDROME,
                baseUrl = server.url("/").toString().trimEnd('/'),
                username = "bob",
                password = "pw"
            )
            val source = NavidromeMusicSource(cfg, OkHttpClient())
            val res = source.getTracks(limit = 500, offset = 500)
            org.junit.Assert.assertTrue(res.isFailure)
        } finally {
            server.shutdown()
        }
    }
}
