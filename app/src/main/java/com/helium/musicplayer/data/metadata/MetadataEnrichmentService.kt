package com.helium.musicplayer.data.metadata

import com.helium.musicplayer.core.model.ArtistEnrichment
import com.helium.musicplayer.core.model.Lyrics
import com.helium.musicplayer.core.model.Track
import com.helium.musicplayer.data.AppPreferences
import com.helium.musicplayer.data.db.ArtistMetadataEnrichmentEntity
import com.helium.musicplayer.data.db.LibraryCacheDao
import com.helium.musicplayer.data.db.TrackMetadataEnrichmentEntity
import com.helium.musicplayer.source.local.LrcParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import kotlin.math.abs

@Serializable
private data class LrcLibItemDto(
    val id: Long = 0L,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null
)

@Serializable
private data class ItunesSearchRespDto(
    val results: List<ItunesTrackDto> = emptyList()
)

@Serializable
private data class ItunesTrackDto(
    val trackName: String? = null,
    val artistName: String? = null,
    val collectionName: String? = null,
    val artworkUrl100: String? = null,
    val artworkUrl60: String? = null
)

@Serializable
private data class MusicBrainzRecordingSearchDto(
    val recordings: List<MbRecordingDto> = emptyList()
)

@Serializable
private data class MbRecordingDto(
    val releases: List<MbReleaseDto> = emptyList()
)

@Serializable
private data class MbReleaseDto(
    val id: String = ""
)

@Serializable
private data class DeezerArtistSearchDto(
    val data: List<DeezerArtistDto> = emptyList()
)

@Serializable
private data class DeezerArtistDto(
    val name: String? = null,
    @SerialName("picture_xl") val pictureXl: String? = null,
    @SerialName("picture_big") val pictureBig: String? = null,
    @SerialName("picture_medium") val pictureMedium: String? = null
)

@Serializable
private data class WikiSummaryDto(
    val title: String? = null,
    val extract: String? = null,
    val thumbnail: WikiThumbDto? = null
)

@Serializable
private data class WikiThumbDto(
    val source: String? = null
)

@Serializable
private data class CustomLyricsJsonDto(
    val syncedLyrics: String? = null,
    val lrc: String? = null,
    val lyrics: String? = null,
    val plainLyrics: String? = null
)

@Serializable
private data class LastFmArtistRespDto(
    val artist: LastFmArtistDto? = null
)

@Serializable
private data class LastFmArtistDto(
    val bio: LastFmBioDto? = null,
    val image: List<LastFmImageDto> = emptyList()
)

@Serializable
private data class LastFmBioDto(
    val summary: String? = null
)

@Serializable
private data class LastFmImageDto(
    @SerialName("#text") val url: String? = null,
    val size: String? = null
)

@Serializable
private data class LastFmTrackRespDto(
    val track: LastFmTrackDto? = null
)

@Serializable
private data class LastFmTrackDto(
    val album: LastFmAlbumDto? = null
)

@Serializable
private data class LastFmAlbumDto(
    val image: List<LastFmImageDto> = emptyList()
)

data class CoverCandidate(
    val url: String,
    val title: String,
    val subtitle: String,
    val sourceName: String
)

data class LyricsCandidate(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationSec: Int? = null,
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null,
    val sourceName: String
) {
    val isSynced: Boolean get() = !syncedLyrics.isNullOrBlank()
    val previewSnippet: String
        get() {
            val raw = syncedLyrics?.takeIf { it.isNotBlank() } ?: plainLyrics.orEmpty()
            return raw.lineSequence()
                .map { it.replace(Regex("\\[\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?\\]"), "").trim() }
                .filter { it.isNotBlank() && !it.startsWith("[") }
                .take(2)
                .joinToString(" / ")
        }
}

/**
 * Fetches missing covers, synced lyrics, and artist avatars/bios from open public APIs
 * (LRCLIB, iTunes Search, MusicBrainz/Cover Art Archive, Deezer, Wikipedia, plus optional
 * custom lyrics API / Last.fm key), caching all results permanently in Room.
 */
class MetadataEnrichmentService(
    private val httpClient: OkHttpClient,
    private val cacheDao: LibraryCacheDao? = null,
    private val lrclibBaseUrl: String = "https://lrclib.net",
    private val itunesBaseUrl: String = "https://itunes.apple.com",
    private val musicBrainzBaseUrl: String = "https://musicbrainz.org",
    private val coverArtArchiveBaseUrl: String = "https://coverartarchive.org",
    private val deezerBaseUrl: String = "https://api.deezer.com",
    private val zhWikiBaseUrl: String = "https://zh.wikipedia.org",
    private val enWikiBaseUrl: String = "https://en.wikipedia.org",
    private val lastFmBaseUrl: String = "https://ws.audioscrobbler.com"
) {
    companion object {
        private const val USER_AGENT = "HeliumMusicPlayer/0.8.2 (https://github.com/0xhelium/helium-music-player)"

        /**
         * Returns true when the lyrics are already predominantly Chinese (and contain no Japanese kana
         * or Korean hangul), so AI translation is unnecessary.
         */
        fun isPredominantlyChineseLyrics(lines: List<com.helium.musicplayer.core.model.LyricLine>): Boolean {
            var cjkCount = 0
            var otherLetterCount = 0
            var hasKanaOrHangul = false
            for (line in lines) {
                for (ch in line.text) {
                    val code = ch.code
                    when {
                        // Hiragana / Katakana / Hangul
                        code in 0x3040..0x30FF || code in 0xAC00..0xD7AF -> {
                            hasKanaOrHangul = true
                            otherLetterCount++
                        }
                        // CJK Unified Ideographs
                        code in 0x4E00..0x9FFF -> cjkCount++
                        ch.isLetter() -> otherLetterCount++
                    }
                }
            }
            if (hasKanaOrHangul) return false
            val total = cjkCount + otherLetterCount
            if (total == 0) return false
            return (cjkCount.toFloat() / total.toFloat()) >= 0.55f
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val trackWriteMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun getCachedTrackEnrichment(trackId: String): TrackMetadataEnrichmentEntity? {
        return runCatching { cacheDao?.getTrackMetadata(trackId) }.getOrNull()
    }

    suspend fun saveManualCover(trackId: String, coverUrl: String, sourceName: String = "手动替换") =
        withContext(Dispatchers.IO) {
            saveTrackEnrichment(
                trackId = trackId,
                coverUrl = coverUrl,
                updateCover = true,
                sourceName = sourceName
            )
        }

    suspend fun saveManualLyrics(
        trackId: String,
        syncedLrc: String?,
        plainText: String?,
        sourceName: String = "手动替换"
    ) = withContext(Dispatchers.IO) {
        saveTrackEnrichment(
            trackId = trackId,
            lyricsLrc = syncedLrc?.takeIf { it.isNotBlank() },
            lyricsPlain = plainText?.takeIf { it.isNotBlank() },
            updateLyrics = true,
            sourceName = sourceName
        )
    }

    suspend fun searchCoverCandidates(
        queryTitle: String,
        queryArtist: String,
        prefs: AppPreferences
    ): List<CoverCandidate> = withContext(Dispatchers.IO) {
        if (prefs.offlineModeEnabled) return@withContext emptyList()
        val results = mutableListOf<CoverCandidate>()
        val seenUrls = HashSet<String>()
        val term = listOf(queryTitle, queryArtist)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "未知艺术家" && it != "未知曲目" }
            .joinToString(" ")
        if (term.isBlank()) return@withContext emptyList()

        // 1. iTunes Search (returns rich multiple high-res 600x600 candidates)
        if (prefs.enrichUseItunes) {
            for (country in listOf("cn", "us")) {
                val url = "$itunesBaseUrl/search".toHttpUrlOrNull()?.newBuilder()
                    ?.addQueryParameter("term", term)
                    ?.addQueryParameter("entity", "song")
                    ?.addQueryParameter("limit", "10")
                    ?.addQueryParameter("country", country)
                    ?.build()?.toString() ?: continue
                val body = executeGet(url) ?: continue
                val resp = runCatching { json.decodeFromString(ItunesSearchRespDto.serializer(), body) }.getOrNull()
                    ?: continue
                resp.results.forEach { item ->
                    val rawArt = item.artworkUrl100?.takeIf { it.isNotBlank() } ?: return@forEach
                    val hiRes = rawArt
                        .replace("100x100bb", "600x600bb")
                        .replace("100x100-", "600x600-")
                    if (seenUrls.add(hiRes)) {
                        results += CoverCandidate(
                            url = hiRes,
                            title = item.trackName?.ifBlank { item.collectionName } ?: queryTitle,
                            subtitle = listOfNotNull(item.artistName, item.collectionName).joinToString(" · "),
                            sourceName = "iTunes (${country.uppercase()})"
                        )
                    }
                }
                if (results.size >= 8) break
            }
        }

        // 2. MusicBrainz + Cover Art Archive
        if (prefs.enrichUseMusicBrainz && results.size < 12) {
            val fakeTrack = Track(
                id = "search",
                sourceId = "search",
                sourceType = com.helium.musicplayer.core.model.SourceType.LOCAL,
                sourceName = "",
                remoteId = "",
                title = queryTitle,
                artist = queryArtist,
                album = "",
                durationMs = 0L,
                streamUrl = ""
            )
            fetchCoverFromMusicBrainz(fakeTrack)?.let { mbUrl ->
                if (seenUrls.add(mbUrl)) {
                    results += CoverCandidate(
                        url = mbUrl,
                        title = queryTitle,
                        subtitle = queryArtist,
                        sourceName = "CoverArtArchive"
                    )
                }
            }
        }

        // 3. Optional Last.fm
        if (prefs.lastFmApiKey.isNotBlank()) {
            val fakeTrack = Track(
                id = "search",
                sourceId = "search",
                sourceType = com.helium.musicplayer.core.model.SourceType.LOCAL,
                sourceName = "",
                remoteId = "",
                title = queryTitle,
                artist = queryArtist,
                album = "",
                durationMs = 0L,
                streamUrl = ""
            )
            fetchCoverFromLastFm(fakeTrack, prefs.lastFmApiKey)?.let { lfmUrl ->
                if (seenUrls.add(lfmUrl)) {
                    results += CoverCandidate(
                        url = lfmUrl,
                        title = queryTitle,
                        subtitle = queryArtist,
                        sourceName = "Last.fm"
                    )
                }
            }
        }

        results.take(15)
    }

    suspend fun searchLyricsCandidates(
        queryTitle: String,
        queryArtist: String,
        prefs: AppPreferences
    ): List<LyricsCandidate> = withContext(Dispatchers.IO) {
        if (prefs.offlineModeEnabled) return@withContext emptyList()
        val results = mutableListOf<LyricsCandidate>()
        val cleanTitle = queryTitle.trim()
        val cleanArtist = queryArtist.trim()
            .takeUnless { it == "未知艺术家" || it.equals("Unknown Artist", true) }.orEmpty()
        if (cleanTitle.isEmpty()) return@withContext emptyList()

        // 1. Custom lyrics API if configured
        if (prefs.customLyricsApiUrl.isNotBlank()) {
            val fakeTrack = Track(
                id = "search",
                sourceId = "search",
                sourceType = com.helium.musicplayer.core.model.SourceType.LOCAL,
                sourceName = "",
                remoteId = "",
                title = cleanTitle,
                artist = cleanArtist,
                album = "",
                durationMs = 0L,
                streamUrl = ""
            )
            fetchCustomLyrics(fakeTrack, prefs.customLyricsApiUrl)?.let { (lrc, plain) ->
                results += LyricsCandidate(
                    id = "custom_0",
                    title = cleanTitle,
                    artist = cleanArtist.ifBlank { "未知艺术家" },
                    syncedLyrics = lrc,
                    plainLyrics = plain,
                    sourceName = "自定义接口"
                )
            }
        }

        // 2. LRCLIB search (returns multiple synced/plain candidates)
        if (prefs.enrichUseLrclib) {
            val searchUrl = "$lrclibBaseUrl/api/search".toHttpUrlOrNull()?.newBuilder()?.apply {
                addQueryParameter("track_name", cleanTitle)
                if (cleanArtist.isNotBlank()) addQueryParameter("artist_name", cleanArtist)
            }?.build()?.toString()
            val searchBody = searchUrl?.let { executeGet(it) }
            val list = searchBody?.let {
                runCatching { json.decodeFromString<List<LrcLibItemDto>>(it) }.getOrNull()
            }.orEmpty()
            list
                .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
                .sortedByDescending { !it.syncedLyrics.isNullOrBlank() }
                .take(12)
                .forEachIndexed { idx, item ->
                    results += LyricsCandidate(
                        id = "lrclib_${item.id}_$idx",
                        title = item.trackName?.ifBlank { cleanTitle } ?: cleanTitle,
                        artist = item.artistName?.ifBlank { cleanArtist } ?: cleanArtist,
                        album = item.albumName?.takeIf { it.isNotBlank() },
                        durationSec = item.duration?.toInt(),
                        syncedLyrics = item.syncedLyrics?.takeIf { it.isNotBlank() },
                        plainLyrics = item.plainLyrics?.takeIf { it.isNotBlank() },
                        sourceName = "LRCLIB"
                    )
                }
        }

        results
    }

    suspend fun fetchMissingLyrics(
        track: Track,
        prefs: AppPreferences,
        forceRefresh: Boolean = false
    ): Lyrics? = withContext(Dispatchers.IO) {
        if (!prefs.metadataEnrichEnabled || !prefs.enrichLyricsEnabled) return@withContext null
        if (prefs.offlineModeEnabled) {
            return@withContext cachedLyricsOf(cacheDao?.getTrackMetadata(track.id))
        }

        val existing = runCatching { cacheDao?.getTrackMetadata(track.id) }.getOrNull()
        if (!forceRefresh) {
            cachedLyricsOf(existing)?.let { return@withContext it }
        }

        // 1. Optional custom lyrics API URL (supports {title}, {artist}, {album})
        if (prefs.customLyricsApiUrl.isNotBlank()) {
            fetchCustomLyrics(track, prefs.customLyricsApiUrl)?.let { (lrc, plain) ->
                val parsed = parseLyricsPair(lrc, plain)
                if (parsed != null && !parsed.isEmpty) {
                    saveTrackEnrichment(
                        trackId = track.id,
                        lyricsLrc = lrc?.takeIf { it.isNotBlank() },
                        lyricsPlain = plain?.takeIf { it.isNotBlank() },
                        updateLyrics = true,
                        sourceName = "自定义接口"
                    )
                    return@withContext parsed
                }
            }
        }

        // 2. LRCLIB (free, public, synced LRC + plain lyrics)
        if (prefs.enrichUseLrclib) {
            fetchFromLrclib(track)?.let { (lrc, plain) ->
                val parsed = parseLyricsPair(lrc, plain)
                if (parsed != null && !parsed.isEmpty) {
                    saveTrackEnrichment(
                        trackId = track.id,
                        lyricsLrc = lrc?.takeIf { it.isNotBlank() },
                        lyricsPlain = plain?.takeIf { it.isNotBlank() },
                        updateLyrics = true,
                        sourceName = "LRCLIB"
                    )
                    return@withContext parsed
                }
            }
        }

        null
    }

    suspend fun fetchMissingCoverUrl(
        track: Track,
        prefs: AppPreferences,
        forceRefresh: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        if (!prefs.metadataEnrichEnabled || !prefs.enrichCoversEnabled) return@withContext null
        val existing = runCatching { cacheDao?.getTrackMetadata(track.id) }.getOrNull()
        if (!forceRefresh && !existing?.coverUrl.isNullOrBlank()) {
            return@withContext existing.coverUrl
        }
        if (prefs.offlineModeEnabled) return@withContext null

        // 1. iTunes Search API (fast, reliable, high-res 600x600 artwork)
        if (prefs.enrichUseItunes) {
            fetchCoverFromItunes(track)?.let { url ->
                saveTrackEnrichment(trackId = track.id, coverUrl = url, updateCover = true, sourceName = "iTunes")
                return@withContext url
            }
        }

        // 2. MusicBrainz + Cover Art Archive
        if (prefs.enrichUseMusicBrainz) {
            fetchCoverFromMusicBrainz(track)?.let { url ->
                saveTrackEnrichment(trackId = track.id, coverUrl = url, updateCover = true, sourceName = "CoverArtArchive")
                return@withContext url
            }
        }

        // 3. Optional Last.fm track/album artwork
        if (prefs.lastFmApiKey.isNotBlank()) {
            fetchCoverFromLastFm(track, prefs.lastFmApiKey)?.let { url ->
                saveTrackEnrichment(trackId = track.id, coverUrl = url, updateCover = true, sourceName = "Last.fm")
                return@withContext url
            }
        }

        null
    }

    suspend fun fetchArtistInfo(
        artistName: String,
        prefs: AppPreferences,
        forceRefresh: Boolean = false
    ): ArtistEnrichment? = withContext(Dispatchers.IO) {
        val cleanName = artistName.trim()
        if (cleanName.isBlank() || cleanName == "未知艺术家" || cleanName.equals("Unknown Artist", true)) {
            return@withContext null
        }
        if (!prefs.metadataEnrichEnabled || !prefs.enrichArtistInfoEnabled) return@withContext null

        val key = cleanName.lowercase()
        val cached = runCatching { cacheDao?.getArtistMetadata(key) }.getOrNull()
        if (!forceRefresh && cached != null && (!cached.avatarUrl.isNullOrBlank() || !cached.bio.isNullOrBlank())) {
            return@withContext ArtistEnrichment(
                artistName = cached.artistName,
                avatarUrl = cached.avatarUrl,
                bio = cached.bio,
                sourceName = cached.sourceName
            )
        }
        if (prefs.offlineModeEnabled) return@withContext null

        var avatarUrl: String? = null
        var bio: String? = null
        val sources = mutableListOf<String>()

        if (prefs.enrichUseDeezer) {
            fetchArtistAvatarFromDeezer(cleanName)?.let { url ->
                avatarUrl = url
                sources += "Deezer"
            }
        }

        if (prefs.enrichUseWikipedia) {
            fetchArtistFromWikipedia(cleanName)?.let { (wikiBio, wikiThumb) ->
                if (!wikiBio.isNullOrBlank()) {
                    bio = wikiBio
                    sources += "Wikipedia"
                }
                if (avatarUrl.isNullOrBlank() && !wikiThumb.isNullOrBlank()) {
                    avatarUrl = wikiThumb
                }
            }
        }

        if (prefs.lastFmApiKey.isNotBlank() && (bio.isNullOrBlank() || avatarUrl.isNullOrBlank())) {
            fetchArtistFromLastFm(cleanName, prefs.lastFmApiKey)?.let { (lfmBio, lfmImg) ->
                if (bio.isNullOrBlank() && !lfmBio.isNullOrBlank()) {
                    bio = lfmBio
                    sources += "Last.fm"
                }
                if (avatarUrl.isNullOrBlank() && !lfmImg.isNullOrBlank()) {
                    avatarUrl = lfmImg
                }
            }
        }

        if (avatarUrl.isNullOrBlank() && bio.isNullOrBlank()) return@withContext null

        val sourceLabel = sources.distinct().joinToString(" + ").ifBlank { "公开接口" }
        val entity = ArtistMetadataEnrichmentEntity(
            artistKey = key,
            artistName = cleanName,
            avatarUrl = avatarUrl,
            bio = bio,
            sourceName = sourceLabel,
            updatedAtMs = System.currentTimeMillis()
        )
        runCatching { cacheDao?.upsertArtistMetadata(entity) }
        ArtistEnrichment(
            artistName = cleanName,
            avatarUrl = avatarUrl,
            bio = bio,
            sourceName = sourceLabel
        )
    }

    suspend fun clearAllEnrichedCache() = withContext(Dispatchers.IO) {
        runCatching {
            cacheDao?.clearAllTrackMetadata()
            cacheDao?.clearAllArtistMetadata()
        }
    }

    private suspend fun saveTrackEnrichment(
        trackId: String,
        coverUrl: String? = null,
        lyricsLrc: String? = null,
        lyricsPlain: String? = null,
        updateCover: Boolean = false,
        updateLyrics: Boolean = false,
        sourceName: String
    ) {
        trackWriteMutex.lock()
        try {
            val latest = runCatching { cacheDao?.getTrackMetadata(trackId) }.getOrNull()
            val merged = TrackMetadataEnrichmentEntity(
                trackId = trackId,
                coverUrl = if (updateCover) coverUrl else latest?.coverUrl,
                lyricsLrc = if (updateLyrics) lyricsLrc else latest?.lyricsLrc,
                lyricsPlain = if (updateLyrics) lyricsPlain else latest?.lyricsPlain,
                sourceName = sourceName,
                updatedAtMs = System.currentTimeMillis()
            )
            runCatching { cacheDao?.upsertTrackMetadata(merged) }
        } finally {
            trackWriteMutex.unlock()
        }
    }

    private fun cachedLyricsOf(entity: TrackMetadataEnrichmentEntity?): Lyrics? {
        if (entity == null) return null
        return parseLyricsPair(entity.lyricsLrc, entity.lyricsPlain)
    }

    private fun parseLyricsPair(lrc: String?, plain: String?): Lyrics? {
        if (!lrc.isNullOrBlank()) {
            val parsed = LrcParser.parse(lrc)
            if (parsed != null && parsed.syncedLines.isNotEmpty()) return parsed
        }
        if (!plain.isNullOrBlank()) {
            return LrcParser.parse(plain) ?: Lyrics(plainText = plain.trim())
        }
        return null
    }

    private fun fetchCustomLyrics(track: Track, urlTemplate: String): Pair<String?, String?>? {
        val encodedTitle = URLEncoder.encode(track.title, "UTF-8")
        val encodedArtist = URLEncoder.encode(track.artist, "UTF-8")
        val encodedAlbum = URLEncoder.encode(track.album, "UTF-8")
        val finalUrl = urlTemplate
            .replace("{title}", encodedTitle)
            .replace("{artist}", encodedArtist)
            .replace("{album}", encodedAlbum)
        val body = executeGet(finalUrl) ?: return null
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) {
            val dto = runCatching { json.decodeFromString(CustomLyricsJsonDto.serializer(), trimmed) }.getOrNull()
            val synced = dto?.syncedLyrics?.takeIf { it.isNotBlank() }
                ?: dto?.lrc?.takeIf { it.isNotBlank() }
                ?: dto?.lyrics?.takeIf { it.contains("[0") }
            val plain = dto?.plainLyrics?.takeIf { it.isNotBlank() }
                ?: dto?.lyrics?.takeIf { it.isNotBlank() && synced == null }
            return if (synced != null || plain != null) synced to plain else null
        }
        return if (trimmed.contains("[0")) trimmed to null else null to trimmed
    }

    private fun fetchFromLrclib(track: Track): Pair<String?, String?>? {
        val cleanTitle = track.title.trim()
        val cleanArtist = track.artist.trim().takeUnless { it == "未知艺术家" || it.equals("Unknown Artist", true) }.orEmpty()
        if (cleanTitle.isEmpty()) return null

        // Attempt 1: exact /api/get
        val getUrl = "$lrclibBaseUrl/api/get".toHttpUrlOrNull()?.newBuilder()?.apply {
            addQueryParameter("track_name", cleanTitle)
            if (cleanArtist.isNotBlank()) addQueryParameter("artist_name", cleanArtist)
            if (track.album.isNotBlank() && track.album != "未知专辑") {
                addQueryParameter("album_name", track.album.trim())
            }
            if (track.durationMs > 0L) {
                addQueryParameter("duration", (track.durationMs / 1000L).toString())
            }
        }?.build()?.toString()

        if (getUrl != null) {
            executeGet(getUrl)?.let { body ->
                val dto = runCatching { json.decodeFromString(LrcLibItemDto.serializer(), body) }.getOrNull()
                if (dto != null && (!dto.syncedLyrics.isNullOrBlank() || !dto.plainLyrics.isNullOrBlank())) {
                    return dto.syncedLyrics?.takeIf { it.isNotBlank() } to dto.plainLyrics?.takeIf { it.isNotBlank() }
                }
            }
        }

        // Attempt 2: /api/search picking best duration + synced match
        val searchUrl = "$lrclibBaseUrl/api/search".toHttpUrlOrNull()?.newBuilder()?.apply {
            addQueryParameter("track_name", cleanTitle)
            if (cleanArtist.isNotBlank()) addQueryParameter("artist_name", cleanArtist)
        }?.build()?.toString() ?: return null

        val searchBody = executeGet(searchUrl) ?: return null
        val list = runCatching { json.decodeFromString<List<LrcLibItemDto>>(searchBody) }.getOrNull()
            ?: return null
        val targetSec = track.durationMs / 1000.0
        val best = list
            .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            .sortedWith(
                compareByDescending<LrcLibItemDto> { !it.syncedLyrics.isNullOrBlank() }
                    .thenBy { item ->
                        if (targetSec > 0.0 && item.duration != null) abs(item.duration - targetSec) else 0.0
                    }
            )
            .firstOrNull() ?: return null

        return best.syncedLyrics?.takeIf { it.isNotBlank() } to best.plainLyrics?.takeIf { it.isNotBlank() }
    }

    private fun fetchCoverFromItunes(track: Track): String? {
        val term = listOf(track.title, track.artist)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "未知艺术家" && it != "未知曲目" }
            .joinToString(" ")
        if (term.isBlank()) return null

        for (country in listOf("cn", "us")) {
            val url = "$itunesBaseUrl/search".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("term", term)
                ?.addQueryParameter("entity", "song")
                ?.addQueryParameter("limit", "5")
                ?.addQueryParameter("country", country)
                ?.build()?.toString() ?: continue
            val body = executeGet(url) ?: continue
            val resp = runCatching { json.decodeFromString(ItunesSearchRespDto.serializer(), body) }.getOrNull()
                ?: continue
            val best = resp.results.firstOrNull { !it.artworkUrl100.isNullOrBlank() } ?: continue
            val rawArt = best.artworkUrl100 ?: continue
            return rawArt
                .replace("100x100bb", "600x600bb")
                .replace("100x100-", "600x600-")
        }
        return null
    }

    private fun fetchCoverFromMusicBrainz(track: Track): String? {
        val cleanTitle = track.title.trim().replace("\"", "")
        val cleanArtist = track.artist.trim().replace("\"", "")
            .takeUnless { it == "未知艺术家" || it.equals("Unknown Artist", true) }.orEmpty()
        if (cleanTitle.isEmpty()) return null

        val query = buildString {
            append("recording:\"$cleanTitle\"")
            if (cleanArtist.isNotBlank()) append(" AND artist:\"$cleanArtist\"")
        }
        val url = "$musicBrainzBaseUrl/ws/2/recording/".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("query", query)
            ?.addQueryParameter("fmt", "json")
            ?.addQueryParameter("limit", "3")
            ?.build()?.toString() ?: return null

        val body = executeGet(url) ?: return null
        val resp = runCatching { json.decodeFromString(MusicBrainzRecordingSearchDto.serializer(), body) }.getOrNull()
            ?: return null
        val releaseId = resp.recordings
            .flatMap { it.releases }
            .firstOrNull { it.id.isNotBlank() }
            ?.id ?: return null

        val candidateUrl = "$coverArtArchiveBaseUrl/release/$releaseId/front-500"
        val headReq = Request.Builder()
            .url(candidateUrl)
            .head()
            .header("User-Agent", USER_AGENT)
            .build()
        return runCatching {
            httpClient.newCall(headReq).execute().use { respHead ->
                if (respHead.isSuccessful) respHead.request.url.toString() else null
            }
        }.getOrNull()
    }

    private fun fetchCoverFromLastFm(track: Track, apiKey: String): String? {
        val url = "$lastFmBaseUrl/2.0/".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("method", "track.getInfo")
            ?.addQueryParameter("api_key", apiKey)
            ?.addQueryParameter("artist", track.artist)
            ?.addQueryParameter("track", track.title)
            ?.addQueryParameter("format", "json")
            ?.build()?.toString() ?: return null
        val body = executeGet(url) ?: return null
        val dto = runCatching { json.decodeFromString(LastFmTrackRespDto.serializer(), body) }.getOrNull()
            ?: return null
        return dto.track?.album?.image
            ?.lastOrNull { !it.url.isNullOrBlank() }
            ?.url
            ?.takeIf { it.startsWith("http") }
    }

    private fun fetchArtistAvatarFromDeezer(artistName: String): String? {
        val url = "$deezerBaseUrl/search/artist".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("q", artistName)
            ?.addQueryParameter("limit", "3")
            ?.build()?.toString() ?: return null
        val body = executeGet(url) ?: return null
        val resp = runCatching { json.decodeFromString(DeezerArtistSearchDto.serializer(), body) }.getOrNull()
            ?: return null
        val best = resp.data.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
            ?: resp.data.firstOrNull()
            ?: return null
        return best.pictureXl?.takeIf { it.isNotBlank() }
            ?: best.pictureBig?.takeIf { it.isNotBlank() }
            ?: best.pictureMedium?.takeIf { it.isNotBlank() }
    }

    private fun fetchArtistFromWikipedia(artistName: String): Pair<String?, String?>? {
        val encoded = URLEncoder.encode(artistName.replace(' ', '_'), "UTF-8").replace("+", "%20")
        for (base in listOf(zhWikiBaseUrl, enWikiBaseUrl)) {
            val url = "$base/api/rest_v1/page/summary/$encoded"
            val body = executeGet(url) ?: continue
            val dto = runCatching { json.decodeFromString(WikiSummaryDto.serializer(), body) }.getOrNull()
                ?: continue
            val extract = dto.extract?.trim()?.takeIf { it.length >= 16 }
            val thumb = dto.thumbnail?.source?.takeIf { it.startsWith("http") }
            if (extract != null || thumb != null) {
                return extract?.take(420) to thumb
            }
        }
        return null
    }

    private fun fetchArtistFromLastFm(artistName: String, apiKey: String): Pair<String?, String?>? {
        val url = "$lastFmBaseUrl/2.0/".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("method", "artist.getInfo")
            ?.addQueryParameter("api_key", apiKey)
            ?.addQueryParameter("artist", artistName)
            ?.addQueryParameter("lang", "zh")
            ?.addQueryParameter("format", "json")
            ?.build()?.toString() ?: return null
        val body = executeGet(url) ?: return null
        val dto = runCatching { json.decodeFromString(LastFmArtistRespDto.serializer(), body) }.getOrNull()
            ?: return null
        val cleanBio = dto.artist?.bio?.summary
            ?.replace(Regex("<a[^>]*>.*?</a>"), "")
            ?.replace(Regex("<[^>]+>"), "")
            ?.trim()
            ?.takeIf { it.length >= 12 }
            ?.take(420)
        val img = dto.artist?.image?.lastOrNull { !it.url.isNullOrBlank() }?.url?.takeIf { it.startsWith("http") }
        return if (cleanBio != null || img != null) cleanBio to img else null
    }

    private fun executeGet(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }
}
