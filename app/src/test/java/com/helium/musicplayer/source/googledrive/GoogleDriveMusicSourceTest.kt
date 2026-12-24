package com.helium.musicplayer.source.googledrive

import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.source.RemoteAuthHeaderStore
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveMusicSourceTest {

    @Test
    fun scansFolderTracksRefreshesTokenRegistersBearerAndLoadsSidecarLrc() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/token") -> MockResponse().setResponseCode(200).setBody(
                        """{"access_token":"ya29.test_access","expires_in":3600}"""
                    )
                    path.startsWith("/drive/v3/about") -> MockResponse().setResponseCode(200).setBody(
                        """{"user":{"displayName":"Helium","emailAddress":"user@gmail.com"}}"""
                    )
                    path.startsWith("/drive/v3/files/lrc_1") -> MockResponse().setResponseCode(200).setBody(
                        "[00:05.00]Hello from Google Drive"
                    )
                    path.startsWith("/drive/v3/files") -> MockResponse().setResponseCode(200).setBody(
                        """
                        {
                          "files": [
                            {"id":"f_1","name":"01 - 周杰伦 - 晴天.flac","mimeType":"audio/flac"},
                            {"id":"lrc_1","name":"01 - 周杰伦 - 晴天.lrc","mimeType":"text/plain"}
                          ]
                        }
                        """.trimIndent()
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val authStore = RemoteAuthHeaderStore()
            val client = OkHttpClient.Builder().addInterceptor(authStore.createInterceptor()).build()
            val cfg = ServerConfig(
                id = "gdrive_1",
                name = "我的云盘",
                type = SourceType.GOOGLE_DRIVE,
                baseUrl = "$base/drive/v3",
                username = "",
                password = "",
                googleDriveFolderId = "folder_music",
                googleDriveFolderName = "Lossless",
                googleClientId = "cid-123",
                googleClientSecret = "csec-456",
                googleRefreshToken = "1//refresh-789"
            )
            val source = GoogleDriveMusicSource(
                config = cfg,
                httpClient = client,
                authStore = authStore,
                tokenEndpoint = "$base/token",
                driveApiBase = "$base/drive/v3"
            )

            val conn = source.testConnection()
            assertTrue(conn.isSuccess)
            assertTrue(conn.getOrThrow().contains("user@gmail.com"))

            val tracks = source.getTracks(100, 0).getOrThrow()
            assertEquals(1, tracks.size)
            val track = tracks[0]
            assertEquals("晴天", track.title)
            assertEquals("周杰伦", track.artist)
            assertEquals("Lossless", track.album)
            assertEquals(1, track.trackNumber)
            assertEquals("flac", track.suffix)

            // Dynamic Bearer header registered for ExoPlayer streaming URLs
            val bearer = authStore.findHeaderForUrl(track.streamUrl)
            assertEquals("Bearer ya29.test_access", bearer)

            // Sidecar .lrc lyrics
            val lyrics = source.getLyrics(track).getOrNull()
            assertNotNull(lyrics)
            assertEquals("Hello from Google Drive", lyrics!!.syncedLines[0].text)
        } finally {
            server.shutdown()
        }
    }
}
