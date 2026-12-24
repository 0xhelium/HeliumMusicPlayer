package com.helium.musicplayer.source.navidrome

import com.helium.musicplayer.core.model.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubsonicAuthTest {

    @Test
    fun `normalizeBaseUrl adds https scheme and strips trailing slash and rest`() {
        assertEquals("https://music.example.com", SubsonicAuth.normalizeBaseUrl("music.example.com/"))
        assertEquals("http://192.168.1.50:4533", SubsonicAuth.normalizeBaseUrl("http://192.168.1.50:4533/"))
        assertEquals("https://nas.local/music", SubsonicAuth.normalizeBaseUrl("https://nas.local/music/rest/"))
    }

    @Test
    fun `buildEndpointUrl uses md5 token and salt by default`() {
        val cfg = ServerConfig(
            id = "s1",
            name = "Home",
            baseUrl = "https://music.example.com",
            username = "alice",
            password = "secret"
        )
        val url = SubsonicAuth.buildEndpointUrl(
            config = cfg,
            endpoint = "ping",
            saltOverride = "abcdef123456"
        )

        assertEquals("/rest/ping.view", url.encodedPath)
        assertEquals("alice", url.queryParameter("u"))
        assertEquals("abcdef123456", url.queryParameter("s"))
        assertEquals(SubsonicAuth.md5Hex("secretabcdef123456"), url.queryParameter("t"))
        assertNull(url.queryParameter("p"))
        assertEquals(SubsonicAuth.API_VERSION, url.queryParameter("v"))
        assertEquals(SubsonicAuth.CLIENT_NAME, url.queryParameter("c"))
        assertEquals("json", url.queryParameter("f"))
    }

    @Test
    fun `buildEndpointUrl supports legacy hex password auth`() {
        val cfg = ServerConfig(
            id = "s2",
            name = "Legacy",
            baseUrl = "http://10.0.0.2:4533",
            username = "bob",
            password = "abc",
            useLegacyAuth = true
        )
        val url = SubsonicAuth.buildEndpointUrl(cfg, "ping")

        assertEquals("enc:616263", url.queryParameter("p"))
        assertNull(url.queryParameter("t"))
        assertNull(url.queryParameter("s"))
        assertNotNull(url.queryParameter("u"))
        assertTrue(url.toString().startsWith("http://10.0.0.2:4533/rest/ping.view"))
    }
}
