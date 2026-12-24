package com.helium.musicplayer.data.ai

import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.ListeningStatsSummary
import com.helium.musicplayer.data.db.PlayHistoryEntity
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepSeekServiceTest {

    private fun makeTrack(
        idx: Int,
        artist: String = "Artist ${idx % 30}",
        genre: String = "Indie",
        playCount: Int = 0,
        starred: Boolean = false
    ): Track = Track(
        id = "nav:s$idx",
        sourceId = "nav",
        sourceType = SourceType.NAVIDROME,
        sourceName = "Navidrome",
        remoteId = "s$idx",
        title = "Song $idx",
        artist = artist,
        album = "Album ${idx % 20}",
        durationMs = 210_000L,
        genre = genre,
        streamUrl = "https://example.com/stream/s$idx",
        isStarred = starred,
        playCount = playCount
    )

    @Test
    fun buildCandidatePool_respectsHighLimitUpTo500AndIncludesFrequentAndStarred() {
        val allTracks = (1..900).map { i ->
            makeTrack(
                idx = i,
                playCount = if (i <= 40) 50 - i else 0,
                starred = i in 41..90
            )
        }
        val history = listOf(
            PlayHistoryEntity(
                trackId = "nav:s1",
                sourceId = "nav",
                sourceName = "Navidrome",
                title = "Song 1",
                artist = "Artist 1",
                album = "Album 1",
                albumId = null,
                artistId = null,
                coverArtUrl = null,
                coverArtKey = null,
                playedAtMs = System.currentTimeMillis(),
                listenedMs = 180_000L
            )
        )

        val pool450 = DeepSeekService.buildCandidatePool(
            tracks = allTracks,
            starredTracks = emptyList(),
            history = history,
            maxCandidates = 450
        )
        assertEquals(450, pool450.size)
        assertEquals(450, pool450.map { it.id }.distinct().size)
        assertTrue(pool450.any { it.id == "nav:s1" })
        assertTrue(pool450.count { it.isStarred } >= 40)

        val pool500 = DeepSeekService.buildCandidatePool(
            tracks = allTracks,
            starredTracks = emptyList(),
            history = history,
            maxCandidates = 500
        )
        assertEquals(500, pool500.size)
    }

    @Test
    fun parsePlaylistResponse_mapsValidIndicesAndFiltersHallucinationsAndDuplicates() {
        val service = DeepSeekService(OkHttpClient())
        val candidates = (1..5).map { makeTrack(it) }
        val raw = """
            ```json
            {
              "title": "深夜微醺",
              "description": "安静耐听的私人精选",
              "moodTag": "深夜心流",
              "picks": [
                {"idx": 2, "reason": "旋律柔和适合夜间"},
                {"idx": 2, "reason": "重复编号应去重"},
                {"idx": 999, "reason": "越界幻觉编号应丢弃"},
                {"idx": 0, "reason": "非法 0 编号应丢弃"},
                {"idx": 5, "reason": "收尾氛围很契合"}
              ]
            }
            ```
        """.trimIndent()

        val result = service.parsePlaylistResponse(raw, candidates)
        assertEquals("深夜微醺", result.title)
        assertEquals("深夜心流", result.moodTag)
        assertEquals(2, result.picks.size)
        assertEquals("nav:s2", result.picks[0].track.id)
        assertEquals("旋律柔和适合夜间", result.picks[0].reason)
        assertEquals("nav:s5", result.picks[1].track.id)
    }

    @Test
    fun generatePlaylistAndInsight_workWithMockDeepSeekServer() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "choices": [
                        {
                          "message": {
                            "role": "assistant",
                            "content": "{\"title\":\"雨夜漫游\",\"description\":\"从常听里挑出的温柔旋律\",\"moodTag\":\"雨夜微光\",\"picks\":[{\"idx\":1,\"reason\":\"你最近反复循环的歌\"},{\"idx\":3,\"reason\":\"同风格宝藏延伸\"}]}"
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "choices": [
                        {
                          "message": {
                            "role": "assistant",
                            "content": "{\"personaTag\":\"深夜旋律收藏家\",\"summary\":\"你偏爱克制耐听的独立旋律，夜晚听歌最为专注。\"}"
                          }
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )
        server.start()
        try {
            val service = DeepSeekService(OkHttpClient())
            val tracks = listOf(
                makeTrack(1, playCount = 12, starred = true),
                makeTrack(2, playCount = 3),
                makeTrack(3, playCount = 0)
            )
            val baseUrl = server.url("/").toString().trimEnd('/')

            val playlistRes = service.generatePlaylist(
                apiKey = "sk-test-key",
                baseUrl = baseUrl,
                model = "deepseek-chat",
                tracks = tracks,
                starredTracks = emptyList(),
                history = emptyList(),
                scenePrompt = "雨天听的歌",
                targetCount = 2,
                candidateLimit = 450
            )
            assertTrue(playlistRes.isSuccess)
            val playlist = playlistRes.getOrThrow()
            assertEquals("雨夜漫游", playlist.title)
            assertEquals(2, playlist.picks.size)
            assertEquals("nav:s1", playlist.picks[0].track.id)
            assertEquals("nav:s3", playlist.picks[1].track.id)

            val recordedReq = server.takeRequest()
            assertEquals("Bearer sk-test-key", recordedReq.getHeader("Authorization"))
            assertEquals("/chat/completions", recordedReq.path)

            val insightRes = service.generateListeningInsight(
                apiKey = "sk-test-key",
                baseUrl = baseUrl,
                model = "deepseek-chat",
                stats = ListeningStatsSummary(windowDays = 7, totalPlays = 18, totalHours = 1.2f),
                tracks = tracks,
                history = emptyList()
            )
            assertTrue(insightRes.isSuccess)
            val insight = insightRes.getOrThrow()
            assertEquals("深夜旋律收藏家", insight.personaTag)
            assertTrue(insight.summary.contains("独立旋律"))
        } finally {
            server.shutdown()
        }
    }
}
