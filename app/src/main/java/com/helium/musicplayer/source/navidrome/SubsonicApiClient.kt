package com.helium.musicplayer.source.navidrome

import com.helium.musicplayer.core.model.AlbumListType
import com.helium.musicplayer.core.model.ServerConfig
import com.helium.musicplayer.data.NetworkQualityMonitor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SubsonicApiException(
    val code: Int,
    override val message: String
) : IOException("Subsonic error ($code): $message")

class SubsonicApiClient(
    private val config: ServerConfig,
    private val httpClient: OkHttpClient,
    private val networkMonitor: NetworkQualityMonitor? = null,
    private val json: Json = DefaultJson
) {
    companion object {
        val DefaultJson: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }

    private val coverArtSalt = SubsonicAuth.stableSaltForCache(config.id)

    @Volatile
    private var resolvedBaseUrl: String = config.baseUrl

    private suspend fun effectiveConfig(): ServerConfig {
        val preferred = networkMonitor?.resolvePreferredBaseUrl(config) ?: config.baseUrl
        resolvedBaseUrl = preferred
        return config.copy(baseUrl = preferred)
    }

    suspend fun ping(): SubsonicResponse = execute("ping")

    suspend fun getScanStatus(): ScanStatusDto? = execute("getScanStatus").scanStatus

    suspend fun getAlbumList2(
        type: AlbumListType = AlbumListType.RECENT,
        size: Int = 60,
        offset: Int = 0
    ): List<AlbumDto> {
        val resp = execute(
            "getAlbumList2",
            listOf(
                "type" to type.apiValue,
                "size" to size.toString(),
                "offset" to offset.toString()
            )
        )
        return resp.albumList2?.album.orEmpty()
    }

    suspend fun getAlbum(albumId: String): AlbumDto? {
        val resp = execute("getAlbum", listOf("id" to albumId))
        return resp.album
    }

    suspend fun getArtists(): List<ArtistDto> {
        val resp = execute("getArtists")
        return resp.artists?.index.orEmpty().flatMap { it.artist }
    }

    suspend fun getArtist(artistId: String): ArtistDetailDto? {
        val resp = execute("getArtist", listOf("id" to artistId))
        return resp.artist
    }

    suspend fun getPlaylists(): List<PlaylistDto> {
        val resp = execute("getPlaylists")
        return resp.playlists?.playlist.orEmpty()
    }

    suspend fun getPlaylist(playlistId: String): PlaylistDto? {
        val resp = execute("getPlaylist", listOf("id" to playlistId))
        return resp.playlist
    }

    suspend fun createPlaylist(name: String, songIds: List<String> = emptyList()): PlaylistDto? {
        val params = buildList {
            add("name" to name)
            songIds.forEach { add("songId" to it) }
        }
        return execute("createPlaylist", params).playlist
    }

    suspend fun updatePlaylist(
        playlistId: String,
        newName: String? = null,
        songIdsToAdd: List<String> = emptyList(),
        songIndexesToRemove: List<Int> = emptyList()
    ) {
        val params = buildList {
            add("playlistId" to playlistId)
            newName?.let { add("name" to it) }
            songIdsToAdd.forEach { add("songIdToAdd" to it) }
            songIndexesToRemove.forEach { add("songIndexToRemove" to it.toString()) }
        }
        execute("updatePlaylist", params)
    }

    suspend fun deletePlaylist(playlistId: String) {
        execute("deletePlaylist", listOf("id" to playlistId))
    }

    suspend fun search3(
        query: String,
        artistCount: Int = 20,
        albumCount: Int = 20,
        songCount: Int = 100,
        songOffset: Int = 0
    ): SearchResult3Dto {
        val resp = execute(
            "search3",
            listOf(
                "query" to query,
                "artistCount" to artistCount.toString(),
                "albumCount" to albumCount.toString(),
                "songCount" to songCount.toString(),
                "songOffset" to songOffset.toString()
            )
        )
        return resp.searchResult3 ?: SearchResult3Dto()
    }

    suspend fun getRandomSongs(size: Int = 100): List<SongDto> {
        val resp = execute("getRandomSongs", listOf("size" to size.toString()))
        return resp.randomSongs?.song.orEmpty()
    }

    suspend fun getStarred2(): Starred2Dto {
        val resp = execute("getStarred2")
        return resp.starred2 ?: Starred2Dto()
    }

    suspend fun getSimilarSongs2(songId: String, count: Int = 12): List<SongDto> {
        val resp = execute(
            "getSimilarSongs2",
            listOf(
                "id" to songId,
                "count" to count.coerceIn(1, 50).toString()
            )
        )
        return resp.similarSongs2?.song.orEmpty()
    }

    suspend fun star(songId: String) {
        execute("star", listOf("id" to songId))
    }

    suspend fun unstar(songId: String) {
        execute("unstar", listOf("id" to songId))
    }

    suspend fun getLyricsBySongId(songId: String): List<StructuredLyricsDto> {
        val resp = execute("getLyricsBySongId", listOf("id" to songId))
        return resp.lyricsList?.structuredLyrics.orEmpty()
    }

    suspend fun getPlainLyrics(artist: String, title: String): PlainLyricsDto? {
        val resp = execute(
            "getLyrics",
            listOf("artist" to artist, "title" to title)
        )
        return resp.lyrics
    }

    suspend fun scrobble(songId: String, submission: Boolean) {
        execute(
            "scrobble",
            listOf(
                "id" to songId,
                "submission" to submission.toString(),
                "time" to System.currentTimeMillis().toString()
            )
        )
    }

    fun buildStreamUrl(songId: String): String {
        val (bitRate, format) = networkMonitor?.resolveBitrateAndFormat(config)
            ?: (config.maxBitRateKbps to config.preferredFormat)
        val params = buildMap {
            put("id", songId)
            if (bitRate > 0) {
                put("maxBitRate", bitRate.toString())
                if (format.isNotBlank() && format != "raw") {
                    put("format", format)
                }
            } else {
                put("format", "raw")
            }
        }
        return SubsonicAuth.buildEndpointUrl(
            config = config.copy(baseUrl = resolvedBaseUrl),
            endpoint = "stream",
            params = params
        ).toString()
    }

    fun buildCoverArtUrl(coverArtId: String?, sizePx: Int = 512): String? {
        if (coverArtId.isNullOrBlank()) return null
        return SubsonicAuth.buildEndpointUrl(
            config = config.copy(baseUrl = resolvedBaseUrl),
            endpoint = "getCoverArt",
            params = mapOf(
                "id" to coverArtId,
                "size" to sizePx.toString()
            ),
            saltOverride = coverArtSalt
        ).toString()
    }

    private suspend fun execute(
        endpoint: String,
        params: List<Pair<String, String>> = emptyList()
    ): SubsonicResponse {
        val cfg = effectiveConfig()
        val baseUrlObj = SubsonicAuth.buildEndpointUrl(config = cfg, endpoint = endpoint)
        val urlBuilder = baseUrlObj.newBuilder()
        params.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        val url = urlBuilder.build()

        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        val bodyText = httpClient.newCall(request).awaitBody()
        val envelope = json.decodeFromString(SubsonicEnvelope.serializer(), bodyText)
        val subsonicResp = envelope.response
        if (subsonicResp.status != "ok") {
            val err = subsonicResp.error
            throw SubsonicApiException(
                code = err?.code ?: -1,
                message = err?.message ?: "服务器返回异常状态: ${subsonicResp.status}"
            )
        }
        return subsonicResp
    }

    private suspend fun Call.awaitBody(): String = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        cont.resumeWithException(
                            IOException("HTTP ${resp.code}: ${resp.message}")
                        )
                        return
                    }
                    val text = resp.body?.string()
                    if (text == null) {
                        cont.resumeWithException(IOException("Empty response body"))
                    } else {
                        cont.resume(text)
                    }
                }
            }
        })
    }
}
