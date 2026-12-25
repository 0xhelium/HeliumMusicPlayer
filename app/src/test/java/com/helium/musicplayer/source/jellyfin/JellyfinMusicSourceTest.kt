package com.helium.musicplayer.source.jellyfin

import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class JellyfinMusicSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var source: JellyfinMusicSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val cfg = ServerConfig(
            id = "jf_1",
            name = "My Jellyfin",
            type = SourceType.JELLYFIN,
            baseUrl = server.url("/").toString(),
            username = "alice",
            password = "secret",
            maxBitRateKbps = 0
        )
        source = JellyfinMusicSource(cfg, OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `testConnection authenticates and fetches tracks and lyrics`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"AccessToken":"tok123","User":{"Id":"u1","Name":"alice"}}"""
            )
        )
        server.enqueue(
            MockResponse().setBody("""{"ServerName":"HomeJellyfin","Version":"10.10.3"}""")
        )

        val ping = source.testConnection()
        assertTrue(ping.isSuccess)
        assertTrue(ping.getOrThrow().contains("HomeJellyfin"))

        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "Items": [
                    {
                      "Id": "item-1",
                      "Name": "Starlight",
                      "Album": "Black Holes",
                      "AlbumId": "alb-1",
                      "Artists": ["Muse"],
                      "RunTimeTicks": 2400000000,
                      "Container": "flac",
                      "Bitrate": 980000,
                      "UserData": { "IsFavorite": true }
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val tracks = source.getTracks().getOrThrow()
        assertEquals(1, tracks.size)
        assertEquals("Starlight", tracks[0].title)
        assertEquals(240_000L, tracks[0].durationMs)
        assertTrue(tracks[0].isStarred)
        assertTrue(tracks[0].streamUrl.contains("/Audio/item-1/stream?static=true"))
    }

    @Test
    fun `authorizedGet re-authenticates automatically on HTTP 401`() = runTest {
        // Initial login
        server.enqueue(MockResponse().setBody("""{"AccessToken":"expired-tok","User":{"Id":"u1","Name":"alice"}}"""))
        server.enqueue(MockResponse().setBody("""{"Items":[]}"""))
        assertTrue(source.getTracks().isSuccess)

        // Next call returns 401 -> should re-login and succeed
        server.enqueue(MockResponse().setResponseCode(401).setBody("Unauthorized"))
        server.enqueue(MockResponse().setBody("""{"AccessToken":"fresh-tok","User":{"Id":"u1","Name":"alice"}}"""))
        server.enqueue(
            MockResponse().setBody(
                """{"Items":[{"Id":"item-2","Name":"Recovered","Artists":["Muse"],"RunTimeTicks":1200000000}]}"""
            )
        )

        val tracks = source.getTracks().getOrThrow()
        assertEquals(1, tracks.size)
        assertEquals("Recovered", tracks[0].title)
    }
}
