package com.helium.musicplayer.data

import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.db.PlayHistoryEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class MixKind(val title: String, val subtitle: String) {
    FREQUENT_HITS("常听热曲", "高播放热度加权采样"),
    FAVORITE_MIX("最爱混音", "围绕你的收藏曲目混采"),
    RECENT_MIX("最近混音", "近期听过与新入库混合"),
    RANDOM_ROAM("随机漫游", "全曲库随机探索")
}

data class SmartRediscoveryBuckets(
    val unheardNew: List<Track> = emptyList(),
    val forgottenFavorites: List<Track> = emptyList(),
    val nostalgicOldies: List<Track> = emptyList(),
    val frequentUnstarred: List<Track> = emptyList()
)

data class ListeningStatsSummary(
    val windowDays: Int = 7,
    val currentDailyCounts: List<Int> = emptyList(),
    val previousDailyCounts: List<Int> = emptyList(),
    val dateLabels: List<String> = emptyList(),
    val totalPlays: Int = 0,
    val totalHours: Float = 0f,
    val uniqueArtists: Int = 0,
    val uniqueAlbums: Int = 0,
    val starredCount: Int = 0,
    val streakDays: Int = 0,
    val peakInsight: String = "开始播放音乐后，这里会生成你的听歌习惯分析"
)

sealed interface RecentShortcut {
    val key: String
    val title: String
    val subtitle: String
    val coverArtUrl: String?
    val coverArtKey: String?

    data class ArtistShortcut(
        val artist: Artist,
        val songCountHint: Int
    ) : RecentShortcut {
        override val key: String = "ar_${artist.id}"
        override val title: String = artist.name
        override val subtitle: String = "歌手 · ${if (songCountHint > 0) "$songCountHint 首" else "${artist.albumCount} 张专辑"}"
        override val coverArtUrl: String? = artist.coverArtUrl
        override val coverArtKey: String? = artist.coverArtKey?.let { "cover:${artist.sourceId}:$it" }
    }

    data class AlbumShortcut(val album: Album) : RecentShortcut {
        override val key: String = "al_${album.id}"
        override val title: String = album.title
        override val subtitle: String = "专辑 · ${album.songCount} 首"
        override val coverArtUrl: String? = album.coverArtUrl
        override val coverArtKey: String? = album.coverArtKey?.let { "cover:${album.sourceId}:$it" }
    }

    data class PlaylistShortcut(val playlist: Playlist) : RecentShortcut {
        override val key: String = "pl_${playlist.id}"
        override val title: String = playlist.name
        override val subtitle: String = "歌单 · ${playlist.songCount} 首"
        override val coverArtUrl: String? = playlist.coverArtUrl
        override val coverArtKey: String? = playlist.coverArtKey?.let { "cover:${playlist.sourceId}:$it" }
    }

    data class SmartBucketShortcut(
        val bucketKey: String,
        override val title: String,
        val tracks: List<Track>
    ) : RecentShortcut {
        override val key: String = "sb_$bucketKey"
        override val subtitle: String = "拾遗 · ${tracks.size} 首"
        override val coverArtUrl: String? = null
        override val coverArtKey: String? = null
    }
}

object ListeningStatsEngine {

    private const val DAY_MS = 86_400_000L

    fun computeRediscoveryBuckets(
        tracks: List<Track>,
        history: List<PlayHistoryEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): SmartRediscoveryBuckets {
        if (tracks.isEmpty()) return SmartRediscoveryBuckets()

        val thirtyDaysAgo = nowMs - 30L * DAY_MS
        val sixtyDaysAgo = nowMs - 60L * DAY_MS

        val localCountByTrack = history.groupingBy { it.trackId }.eachCount()
        val localRecent60ByTrack = history.filter { it.playedAtMs >= sixtyDaysAgo }
            .groupingBy { it.trackId }.eachCount()
        val localLastPlayedByTrack = history.groupBy { it.trackId }
            .mapValues { (_, entries) -> entries.maxOf { it.playedAtMs } }

        fun effectivePlayCount(t: Track): Int = maxOf(t.playCount, localCountByTrack[t.id] ?: 0)
        fun effectiveLastPlayed(t: Track): Long? = listOfNotNull(t.lastPlayedMs, localLastPlayedByTrack[t.id]).maxOrNull()

        val unheardNew = tracks.filter { t ->
            effectivePlayCount(t) == 0 && (t.createdMs == null || t.createdMs >= thirtyDaysAgo)
        }.take(300)

        val forgottenFavorites = tracks.filter { t ->
            if (!t.isStarred) return@filter false
            val last = effectiveLastPlayed(t)
            last == null || last < sixtyDaysAgo
        }

        val nostalgicOldies = tracks.filter { t ->
            val plays = effectivePlayCount(t)
            val last = effectiveLastPlayed(t)
            plays >= 5 && (last == null || last < sixtyDaysAgo)
        }.sortedByDescending { effectivePlayCount(it) }

        val frequentUnstarred = tracks.filter { t ->
            if (t.isStarred) return@filter false
            val recentPlays = localRecent60ByTrack[t.id] ?: 0
            recentPlays >= 5 || (effectivePlayCount(t) >= 5 && (effectiveLastPlayed(t) ?: 0L) >= sixtyDaysAgo)
        }.sortedByDescending { maxOf(localRecent60ByTrack[it.id] ?: 0, effectivePlayCount(it)) }

        return SmartRediscoveryBuckets(
            unheardNew = unheardNew,
            forgottenFavorites = forgottenFavorites,
            nostalgicOldies = nostalgicOldies,
            frequentUnstarred = frequentUnstarred
        )
    }

    fun sampleMix(
        kind: MixKind,
        tracks: List<Track>,
        starredTracks: List<Track>,
        history: List<PlayHistoryEntity>,
        limit: Int = 35
    ): List<Track> {
        if (tracks.isEmpty()) return emptyList()
        val localCounts = history.groupingBy { it.trackId }.eachCount()
        return when (kind) {
            MixKind.FREQUENT_HITS -> {
                val top = tracks.sortedByDescending { maxOf(it.playCount, localCounts[it.id] ?: 0) }
                    .take((limit * 2).coerceAtLeast(50))
                top.shuffled().take(limit)
            }

            MixKind.FAVORITE_MIX -> {
                val favs = (starredTracks + tracks.filter { it.isStarred }).distinctBy { it.id }
                val base = if (favs.isNotEmpty()) favs else tracks
                base.shuffled().take(limit)
            }

            MixKind.RECENT_MIX -> {
                val recentIds = history.take(60).map { it.trackId }.toSet()
                val recentPool = tracks.filter { it.id in recentIds }
                val newestPool = tracks.sortedByDescending { it.createdMs ?: 0L }.take(60)
                (recentPool + newestPool).distinctBy { it.id }.shuffled().take(limit)
            }

            MixKind.RANDOM_ROAM -> tracks.shuffled().take(limit)
        }
    }

    fun computeStats(
        history: List<PlayHistoryEntity>,
        starredCount: Int,
        windowDays: Int = 7,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningStatsSummary {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val formatter = DateTimeFormatter.ofPattern("MM.dd")

        val currentStartDate = today.minusDays((windowDays - 1).toLong())
        val prevStartDate = currentStartDate.minusDays(windowDays.toLong())

        val currentCounts = IntArray(windowDays)
        val prevCounts = IntArray(windowDays)
        val labels = (0 until windowDays).map { idx ->
            currentStartDate.plusDays(idx.toLong()).format(formatter)
        }

        val currentEntries = mutableListOf<PlayHistoryEntity>()
        val allActiveDates = mutableSetOf<LocalDate>()

        for (entry in history) {
            val zdt = Instant.ofEpochMilli(entry.playedAtMs).atZone(zoneId)
            val d = zdt.toLocalDate()
            allActiveDates.add(d)
            if (!d.isBefore(currentStartDate) && !d.isAfter(today)) {
                val idx = (d.toEpochDay() - currentStartDate.toEpochDay()).toInt()
                if (idx in 0 until windowDays) {
                    currentCounts[idx]++
                    currentEntries.add(entry)
                }
            } else if (!d.isBefore(prevStartDate) && d.isBefore(currentStartDate)) {
                val idx = (d.toEpochDay() - prevStartDate.toEpochDay()).toInt()
                if (idx in 0 until windowDays) {
                    prevCounts[idx]++
                }
            }
        }

        // Compute consecutive streak ending today (or yesterday if not played yet today)
        var streak = 0
        var cursor = if (today in allActiveDates) today else today.minusDays(1)
        while (cursor in allActiveDates) {
            streak++
            cursor = cursor.minusDays(1)
        }

        val totalPlays = currentEntries.size
        val totalHours = currentEntries.sumOf { it.listenedMs }.toFloat() / 3_600_000f
        val uniqueArtists = currentEntries.map { it.artist }.filter { it.isNotBlank() }.distinct().size
        val uniqueAlbums = currentEntries.map { it.album }.filter { it.isNotBlank() }.distinct().size

        val peakInsight = if (currentEntries.isEmpty()) {
            "这 $windowDays 天暂无播放记录，播放几首歌后将生成你的听歌画像"
        } else {
            val hourBuckets = IntArray(12) // 2-hour windows: 0-2, 2-4, ..., 22-24
            val dayOfWeekCounts = IntArray(7) // Mon=0..Sun=6
            currentEntries.forEach { entry ->
                val zdt = Instant.ofEpochMilli(entry.playedAtMs).atZone(zoneId)
                hourBuckets[(zdt.hour / 2).coerceIn(0, 11)]++
                dayOfWeekCounts[(zdt.dayOfWeek.value - 1).coerceIn(0, 6)]++
            }
            val peakBucket = hourBuckets.indices.maxByOrNull { hourBuckets[it] } ?: 0
            val startHour = peakBucket * 2
            val endHour = startHour + 2
            val peakDow = dayOfWeekCounts.indices.maxByOrNull { dayOfWeekCounts[it] } ?: 0
            val dowNames = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
            "这 $windowDays 天最常在 $startHour–$endHour 点听，${dowNames[peakDow]}听得最多"
        }

        return ListeningStatsSummary(
            windowDays = windowDays,
            currentDailyCounts = currentCounts.toList(),
            previousDailyCounts = prevCounts.toList(),
            dateLabels = labels,
            totalPlays = totalPlays,
            totalHours = totalHours,
            uniqueArtists = uniqueArtists,
            uniqueAlbums = uniqueAlbums,
            starredCount = starredCount,
            streakDays = streak,
            peakInsight = peakInsight
        )
    }

    fun buildRecentShortcuts(
        history: List<PlayHistoryEntity>,
        artists: List<Artist>,
        albums: List<Album>,
        playlists: List<Playlist>,
        buckets: SmartRediscoveryBuckets
    ): List<RecentShortcut> {
        val result = mutableListOf<RecentShortcut>()
        val artistMap = artists.associateBy { it.name.lowercase() }
        val albumMap = albums.associateBy { it.title.lowercase() }

        val recentArtists = history.map { it.artist }.distinct().mapNotNull { name ->
            artistMap[name.lowercase()]
        }.take(2)
        recentArtists.forEach { ar ->
            val count = history.count { it.artist.equals(ar.name, ignoreCase = true) }
            result += RecentShortcut.ArtistShortcut(ar, count)
        }

        val recentAlbums = history.map { it.album }.distinct().mapNotNull { title ->
            albumMap[title.lowercase()]
        }.take(2)
        recentAlbums.forEach { al ->
            result += RecentShortcut.AlbumShortcut(al)
        }

        playlists.take(1).forEach { pl ->
            result += RecentShortcut.PlaylistShortcut(pl)
        }

        if (buckets.nostalgicOldies.isNotEmpty() && result.size < 6) {
            result += RecentShortcut.SmartBucketShortcut("oldies", "久违的老歌", buckets.nostalgicOldies)
        }
        if (buckets.unheardNew.isNotEmpty() && result.size < 6) {
            result += RecentShortcut.SmartBucketShortcut("unheard", "没听过的新歌", buckets.unheardNew)
        }

        // Fill up to 6 with albums/artists if history is still fresh
        if (result.size < 6) {
            albums.forEach { al ->
                if (result.size < 6 && result.none { it.key == "al_${al.id}" }) {
                    result += RecentShortcut.AlbumShortcut(al)
                }
            }
        }
        if (result.size < 6) {
            artists.forEach { ar ->
                if (result.size < 6 && result.none { it.key == "ar_${ar.id}" }) {
                    result += RecentShortcut.ArtistShortcut(ar, 0)
                }
            }
        }
        return result.take(6)
    }
}
