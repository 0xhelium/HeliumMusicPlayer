package com.helium.musicplayer.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteAuthHeaderStoreTest {

    @Test
    fun matchesExactOriginAndPathBoundaryOnly() {
        val store = RemoteAuthHeaderStore()
        store.registerBasicAuth("https://dav.example.com/music", "alice", "secret")

        // Same origin + exact path or subpath -> matched
        assertNotNull(store.findHeaderForUrl("https://dav.example.com/music"))
        assertNotNull(store.findHeaderForUrl("https://dav.example.com/music/album/track.flac"))

        // Lookalike attacker host -> must NOT match
        assertNull(store.findHeaderForUrl("https://dav.example.com.attacker.test/music/track.flac"))

        // Scheme downgrade -> must NOT match
        assertNull(store.findHeaderForUrl("http://dav.example.com/music/track.flac"))

        // Different port -> must NOT match
        assertNull(store.findHeaderForUrl("https://dav.example.com:8443/music/track.flac"))

        // Sibling path sharing string prefix -> must NOT match
        assertNull(store.findHeaderForUrl("https://dav.example.com/music2/track.flac"))
    }

    @Test
    fun rootOriginScopeMatchesSameOriginOnly() {
        val store = RemoteAuthHeaderStore()
        store.registerBearerOrHeader("https://nas.local:5006", "Bearer tok")

        assertEquals("Bearer tok", store.findHeaderForUrl("https://nas.local:5006/a/b.mp3"))
        assertNull(store.findHeaderForUrl("https://nas.local:50060/a/b.mp3"))
        assertNull(store.findHeaderForUrl("https://nas.local.evil.com:5006/a/b.mp3"))
    }
}
