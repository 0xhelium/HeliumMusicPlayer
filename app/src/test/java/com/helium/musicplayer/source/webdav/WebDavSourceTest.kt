package com.helium.musicplayer.source.webdav

import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.core.model.SourceType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebDavSourceTest {

    private lateinit var server: MockWebServer
    private lateinit var source: WebDavMusicSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val cfg = ServerConfig(
            id = "wd_1",
            name = "NAS WebDAV",
            type = SourceType.WEBDAV,
            baseUrl = server.url("/dav/music").toString(),
            username = "admin",
            password = "pw"
        )
        source = WebDavMusicSource(cfg, OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `WebDavXmlParser and WebDavMusicSource scan audio files and folder cover art`() = runTest {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/music/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/music/cover.jpg</D:href>
                <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/music/01%20-%20Midnight%20City.flac</D:href>
                <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(207).setBody(xml))

        val tracks = source.getTracks().getOrThrow()
        assertEquals(1, tracks.size)
        assertEquals("Midnight City", tracks[0].title)
        assertEquals(1, tracks[0].trackNumber)
        assertEquals("flac", tracks[0].suffix)
        assertTrue(tracks[0].coverArtUrl!!.endsWith("/dav/music/cover.jpg"))
    }

    @Test
    fun `rejects cross-origin hrefs and deduplicates concurrent initial scans`() = runTest {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dav/music/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>https://attacker.example.com/steal/track.flac</D:href>
                <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>https://attacker.example.com/steal/folder/</D:href>
                <D:propstat><D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop></D:propstat>
              </D:response>
              <D:response>
                <D:href>/dav/music/01%20Safe.flac</D:href>
                <D:propstat><D:prop><D:resourcetype/></D:prop></D:propstat>
              </D:response>
            </D:multistatus>
        """.trimIndent()

        // Only enqueue ONE response: if concurrent callers duplicate scans, extra calls would fail
        server.enqueue(MockResponse().setResponseCode(207).setBody(xml))

        val results = listOf(
            async { source.getTracks().getOrThrow().size },
            async { source.getAlbums().getOrThrow().size },
            async { source.getArtists().getOrThrow().size },
            async { source.getLibraryCounts().getOrThrow()?.tracks ?: 0 }
        ).awaitAll()

        assertEquals(1, server.requestCount)
        assertEquals(1, results[0])
        assertEquals(1, results[3])
        assertNull(source.resolveHref("http://localhost", server.url("/dav/music/"), "https://attacker.example.com/x.lrc"))
    }
}
