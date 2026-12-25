package com.helium.musicplayer.data.metadata

import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.AppPreferences
import kotlinx.coroutines.async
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

class MetadataEnrichmentServiceTest {

    private fun sampleTrack() = Track(
        id = "nav:1",
        sourceId = "nav",
        sourceType = SourceType.NAVIDROME,
        sourceName = "Navidrome",
        remoteId = "1",
        title = "晴天",
        artist = "周杰伦",
        album = "叶惠美",
        durationMs = 269_000L,
        streamUrl = "https://music.example.com/rest/stream?id=1"
    )

    @Test
    fun fetchesSyncedLyricsFromLrclibAndUpgradesItunesCoverAndFetchesArtistBio() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/api/get") -> MockResponse().setResponseCode(200).setBody(
                        """{"id":101,"trackName":"晴天","artistName":"周杰伦","syncedLyrics":"[00:28.50]故事的小黄花\n[00:32.10]从出生那年就飘着"}"""
                    )
                    path.startsWith("/search") && path.contains("entity=song") -> MockResponse().setResponseCode(200).setBody(
                        """{"results":[{"trackName":"晴天","artistName":"周杰伦","artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg"}]}"""
                    )
                    path.startsWith("/search/artist") -> MockResponse().setResponseCode(200).setBody(
                        """{"data":[{"name":"周杰伦","picture_xl":"https://cdn.deezer.com/jay_xl.jpg"}]}"""
                    )
                    path.startsWith("/api/rest_v1/page/summary/") -> MockResponse().setResponseCode(200).setBody(
                        """{"title":"周杰伦","extract":"周杰伦是台湾华语流行音乐歌手、词曲作者、音乐制作人。"}"""
                    )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val service = MetadataEnrichmentService(
                httpClient = OkHttpClient(),
                lrclibBaseUrl = base,
                itunesBaseUrl = base,
                musicBrainzBaseUrl = base,
                coverArtArchiveBaseUrl = base,
                deezerBaseUrl = base,
                zhWikiBaseUrl = base,
                enWikiBaseUrl = base,
                lastFmBaseUrl = base
            )
            val prefs = AppPreferences()
            val track = sampleTrack()

            val lyrics = service.fetchMissingLyrics(track, prefs)
            assertNotNull(lyrics)
            assertEquals(2, lyrics!!.syncedLines.size)
            assertEquals("故事的小黄花", lyrics.syncedLines[0].text)

            val coverUrl = service.fetchMissingCoverUrl(track, prefs)
            assertEquals("https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg", coverUrl)

            val artistInfo = service.fetchArtistInfo("周杰伦", prefs)
            assertNotNull(artistInfo)
            assertEquals("https://cdn.deezer.com/jay_xl.jpg", artistInfo!!.avatarUrl)
            assertTrue(artistInfo.bio!!.contains("华语流行音乐"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun detectsChineseLyricsAndAllowsForeignLyricsTranslation() {
        val chineseLines = listOf(
            com.helium.musicplayer.core.model.LyricLine(0L, "故事的小黄花"),
            com.helium.musicplayer.core.model.LyricLine(4000L, "从出生那年就飘着"),
            com.helium.musicplayer.core.model.LyricLine(8000L, "童年的荡秋千 随记忆一直晃到现在")
        )
        assertTrue(MetadataEnrichmentService.isPredominantlyChineseLyrics(chineseLines))

        val englishLines = listOf(
            com.helium.musicplayer.core.model.LyricLine(0L, "Is this the real life"),
            com.helium.musicplayer.core.model.LyricLine(4000L, "Is this just fantasy")
        )
        org.junit.Assert.assertFalse(MetadataEnrichmentService.isPredominantlyChineseLyrics(englishLines))

        // Japanese with Kanji + Hiragana/Katakana should NOT be classified as Chinese
        val japaneseLines = listOf(
            com.helium.musicplayer.core.model.LyricLine(0L, "夢ならばどれほどよかったでしょう"),
            com.helium.musicplayer.core.model.LyricLine(4000L, "未だにあなたのことを夢にみる")
        )
        org.junit.Assert.assertFalse(MetadataEnrichmentService.isPredominantlyChineseLyrics(japaneseLines))

        val koreanLines = listOf(
            com.helium.musicplayer.core.model.LyricLine(0L, "오늘도 빛나는 너에게"),
            com.helium.musicplayer.core.model.LyricLine(4000L, "마음이 닿기를 바라")
        )
        org.junit.Assert.assertFalse(MetadataEnrichmentService.isPredominantlyChineseLyrics(koreanLines))
    }

    @Test
    fun forceRefreshPlainLyricsClearsOldLrcAndConcurrentWritesDoNotClobber() = runBlocking {
        val store = java.util.concurrent.ConcurrentHashMap<String, com.helium.musicplayer.data.db.TrackMetadataEnrichmentEntity>()
        val fakeDao = java.lang.reflect.Proxy.newProxyInstance(
            com.helium.musicplayer.data.db.LibraryCacheDao::class.java.classLoader,
            arrayOf(com.helium.musicplayer.data.db.LibraryCacheDao::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getTrackMetadata" -> store[args[0] as String]
                "upsertTrackMetadata" -> {
                    val entity = args[0] as com.helium.musicplayer.data.db.TrackMetadataEnrichmentEntity
                    store[entity.trackId] = entity
                    Unit
                }
                else -> null
            }
        } as com.helium.musicplayer.data.db.LibraryCacheDao

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.startsWith("/api/get") -> {
                        Thread.sleep(60)
                        MockResponse().setResponseCode(200).setBody(
                            """{"id":102,"trackName":"晴天","artistName":"周杰伦","plainLyrics":"新的纯文本歌词第一行"}"""
                        )
                    }
                    path.startsWith("/search") && path.contains("entity=song") -> {
                        Thread.sleep(40)
                        MockResponse().setResponseCode(200).setBody(
                            """{"results":[{"trackName":"晴天","artistName":"周杰伦","artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg"}]}"""
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val service = MetadataEnrichmentService(
                httpClient = OkHttpClient(),
                cacheDao = fakeDao,
                lrclibBaseUrl = base,
                itunesBaseUrl = base,
                musicBrainzBaseUrl = base,
                coverArtArchiveBaseUrl = base,
                deezerBaseUrl = base,
                zhWikiBaseUrl = base,
                enWikiBaseUrl = base,
                lastFmBaseUrl = base
            )
            val track = sampleTrack()
            // Seed stale synced LRC before force refresh
            store[track.id] = com.helium.musicplayer.data.db.TrackMetadataEnrichmentEntity(
                trackId = track.id,
                coverUrl = null,
                lyricsLrc = "[00:01.00]旧同步歌词",
                lyricsPlain = null,
                sourceName = "LRCLIB",
                updatedAtMs = 1L
            )

            // Run cover & lyrics enrichment concurrently
            val coverJob = async { service.fetchMissingCoverUrl(track, AppPreferences(), forceRefresh = true) }
            val lyricsJob = async { service.fetchMissingLyrics(track, AppPreferences(), forceRefresh = true) }
            val cover = coverJob.await()
            val lyrics = lyricsJob.await()

            assertNotNull(cover)
            assertNotNull(lyrics)
            val saved = store[track.id]
            assertNotNull(saved)
            // Cover and plain lyrics both preserved without clobbering each other
            assertEquals("https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg", saved!!.coverUrl)
            assertEquals("新的纯文本歌词第一行", saved.lyricsPlain)
            // Stale synced LRC must be cleared, not resurrected!
            org.junit.Assert.assertNull(saved.lyricsLrc)
        } finally {
            server.shutdown()
        }
    }
}
