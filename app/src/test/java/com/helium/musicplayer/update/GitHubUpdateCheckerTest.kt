package com.helium.musicplayer.update

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubUpdateCheckerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `SemVerComparator compares version tags accurately`() {
        assertTrue(SemVerComparator.isNewer("v0.3.0", "0.2.1"))
        assertTrue(SemVerComparator.isNewer("0.2.2", "0.2.1"))
        assertTrue(SemVerComparator.isNewer("v1.0.0", "0.9.9"))
        assertFalse(SemVerComparator.isNewer("v0.2.1", "0.2.1"))
        assertFalse(SemVerComparator.isNewer("v0.2.0", "0.2.1"))
    }

    @Test
    fun `checkLatestRelease parses GitHub release metadata and APK asset`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "tag_name": "v0.3.0",
                  "name": "Helium Music Player v0.3.0",
                  "body": "- New discovery dashboard\n- Listening stats",
                  "html_url": "https://github.com/0xhelium/HeliumMusicPlayer/releases/tag/v0.3.0",
                  "assets": [
                    {
                      "name": "HeliumMusicPlayer-v0.3.0-debug.apk",
                      "browser_download_url": "https://github.com/0xhelium/HeliumMusicPlayer/releases/download/v0.3.0/HeliumMusicPlayer-v0.3.0-debug.apk",
                      "size": 30400000
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val checker = GitHubUpdateChecker(
            httpClient = OkHttpClient(),
            apiBaseUrl = server.url("/").toString()
        )
        val info = checker.checkLatestRelease("0.2.1").getOrThrow()
        assertTrue(info.hasUpdate)
        assertEquals("v0.3.0", info.latestVersion)
        assertEquals("HeliumMusicPlayer-v0.3.0-debug.apk", info.apkFileName)
        assertTrue(info.apkDownloadUrl!!.endsWith(".apk"))
        assertEquals(30400000L, info.apkSizeBytes)
    }

    @Test
    fun `checkLatestRelease handles 404 with no releases gracefully`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))

        val checker = GitHubUpdateChecker(
            httpClient = OkHttpClient(),
            apiBaseUrl = server.url("/").toString()
        )
        val info = checker.checkLatestRelease("0.3.0").getOrThrow()
        assertFalse(info.hasUpdate)
        assertEquals("0.3.0", info.latestVersion)
    }

    @Test
    fun `checkLatestRelease prefers release apk over debug apk`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """
                {
                  "tag_name": "v0.7.0",
                  "name": "Helium Music Player v0.7.0",
                  "body": "Release build",
                  "html_url": "https://github.com/0xhelium/HeliumMusicPlayer/releases/tag/v0.7.0",
                  "assets": [
                    {
                      "name": "HeliumMusicPlayer-v0.7.0-debug.apk",
                      "browser_download_url": "https://example.com/debug.apk",
                      "size": 31000000
                    },
                    {
                      "name": "HeliumMusicPlayer-v0.7.0-release.apk",
                      "browser_download_url": "https://example.com/release.apk",
                      "size": 24000000
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val checker = GitHubUpdateChecker(
            httpClient = OkHttpClient(),
            apiBaseUrl = server.url("/").toString()
        )
        val info = checker.checkLatestRelease("0.6.1").getOrThrow()
        assertTrue(info.hasUpdate)
        assertEquals("HeliumMusicPlayer-v0.7.0-release.apk", info.apkFileName)
        assertEquals("https://example.com/release.apk", info.apkDownloadUrl)
        assertEquals(24000000L, info.apkSizeBytes)
    }
}
