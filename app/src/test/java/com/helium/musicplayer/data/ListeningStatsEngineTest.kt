package com.helium.musicplayer.data

import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.db.PlayHistoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ListeningStatsEngineTest {

    private val dayMs = 86_400_000L

    @Test
    fun `computeRediscoveryBuckets classifies all 4 smart buckets accurately`() {
        val now = ZonedDateTime.of(2026, 12, 24, 14, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

        val newUnheard = track("t1", playCount = 0, createdMs = now - 5 * dayMs)
        val forgottenFav = track("t2", playCount = 3, isStarred = true, lastPlayedMs = now - 80 * dayMs)
        val oldie = track("t3", playCount = 12, lastPlayedMs = now - 90 * dayMs)
        val freqUnstarred = track("t4", playCount = 8, isStarred = false, lastPlayedMs = now - 3 * dayMs)

        val buckets = ListeningStatsEngine.computeRediscoveryBuckets(
            tracks = listOf(newUnheard, forgottenFav, oldie, freqUnstarred),
            history = emptyList(),
            nowMs = now
        )

        assertEquals(listOf("t1"), buckets.unheardNew.map { it.id })
        assertEquals(listOf("t2"), buckets.forgottenFavorites.map { it.id })
        assertEquals(listOf("t3"), buckets.nostalgicOldies.map { it.id })
        assertEquals(listOf("t4"), buckets.frequentUnstarred.map { it.id })
    }

    @Test
    fun `computeStats calculates daily counts, previous week comparison, streak, and peak insight`() {
        val nowZdt = ZonedDateTime.of(2026, 12, 24, 14, 30, 0, 0, ZoneOffset.UTC)
        val nowMs = nowZdt.toInstant().toEpochMilli()

        val history = listOf(
            historyEntry("t1", "Jay", "Fantasy", nowZdt.minusDays(0).toInstant().toEpochMilli()),
            historyEntry("t2", "Jay", "Fantasy", nowZdt.minusDays(0).toInstant().toEpochMilli()),
            historyEntry("t3", "G.E.M.", "Heartbeat", nowZdt.minusDays(1).toInstant().toEpochMilli()),
            historyEntry("t4", "Stefanie", "Kite", nowZdt.minusDays(2).toInstant().toEpochMilli()),
            historyEntry("t5", "Jay", "Fantasy", nowZdt.minusDays(8).toInstant().toEpochMilli())
        )

        val stats = ListeningStatsEngine.computeStats(
            history = history,
            starredCount = 4,
            windowDays = 7,
            nowMs = nowMs,
            zoneId = ZoneOffset.UTC
        )

        assertEquals(7, stats.currentDailyCounts.size)
        assertEquals(7, stats.previousDailyCounts.size)
        assertEquals(4, stats.totalPlays)
        assertEquals(3, stats.uniqueArtists)
        assertEquals(3, stats.uniqueAlbums)
        assertEquals(3, stats.streakDays)
        assertEquals(2, stats.currentDailyCounts.last())
        assertEquals(1, stats.previousDailyCounts.sum())
        assertTrue(stats.peakInsight.contains("14–16 点"))
    }

    private fun track(
        id: String,
        playCount: Int = 0,
        isStarred: Boolean = false,
        lastPlayedMs: Long? = null,
        createdMs: Long? = null
    ) = Track(
        id = id,
        sourceId = "nd",
        sourceType = SourceType.NAVIDROME,
        sourceName = "Navidrome",
        remoteId = id,
        title = "Title $id",
        artist = "Artist",
        album = "Album",
        durationMs = 200_000L,
        streamUrl = "https://example.com/$id",
        isStarred = isStarred,
        playCount = playCount,
        lastPlayedMs = lastPlayedMs,
        createdMs = createdMs
    )

    private fun historyEntry(trackId: String, artist: String, album: String, playedAtMs: Long) =
        PlayHistoryEntity(
            trackId = trackId,
            title = "Song $trackId",
            artist = artist,
            album = album,
            albumId = album,
            artistId = artist,
            sourceId = "nd",
            sourceName = "Navidrome",
            coverArtUrl = null,
            coverArtKey = null,
            playedAtMs = playedAtMs,
            listenedMs = 180_000L
        )
}
