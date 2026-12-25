package com.helium.musicplayer.source.navidrome

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SubsonicEnvelope(
    @SerialName("subsonic-response")
    val response: SubsonicResponse
)

@Serializable
data class SubsonicResponse(
    val status: String = "failed",
    val version: String? = null,
    val type: String? = null,
    val serverVersion: String? = null,
    val openSubsonic: Boolean? = null,
    val error: SubsonicError? = null,
    val albumList2: AlbumList2Dto? = null,
    val album: AlbumDto? = null,
    val artists: ArtistsDto? = null,
    val artist: ArtistDetailDto? = null,
    val playlists: PlaylistsDto? = null,
    val playlist: PlaylistDto? = null,
    val searchResult3: SearchResult3Dto? = null,
    val randomSongs: RandomSongsDto? = null,
    val starred2: Starred2Dto? = null,
    val lyrics: PlainLyricsDto? = null,
    val lyricsList: LyricsListDto? = null,
    val scanStatus: ScanStatusDto? = null,
    val similarSongs2: SimilarSongs2Dto? = null,
    val genres: GenresDto? = null
)

@Serializable
data class GenresDto(
    val genre: List<GenreDto> = emptyList()
)

@Serializable
data class GenreDto(
    val songCount: Int = 0,
    val albumCount: Int = 0,
    val value: String = ""
)

@Serializable
data class NavidromeLoginResponse(
    val token: String = "",
    val username: String = ""
)

data class NavidromeRestCounts(
    val tracks: Int? = null,
    val albums: Int? = null,
    val artists: Int? = null,
    val playlists: Int? = null
)

@Serializable
data class SimilarSongs2Dto(
    val song: List<SongDto> = emptyList()
)

@Serializable
data class ScanStatusDto(
    val scanning: Boolean = false,
    val count: Int? = null,
    val folderCount: Int? = null
)

@Serializable
data class SubsonicError(
    val code: Int = 0,
    val message: String = "Unknown Subsonic error"
)

@Serializable
data class AlbumList2Dto(
    val album: List<AlbumDto> = emptyList()
)

@Serializable
data class AlbumDto(
    val id: String,
    val name: String = "",
    val title: String? = null,
    val artist: String = "未知艺术家",
    val artistId: String? = null,
    val coverArt: String? = null,
    val songCount: Int = 0,
    val duration: Long = 0L,
    val year: Int? = null,
    val genre: String? = null,
    val song: List<SongDto> = emptyList()
)

@Serializable
data class ArtistsDto(
    val index: List<ArtistIndexDto> = emptyList()
)

@Serializable
data class ArtistIndexDto(
    val name: String = "",
    val artist: List<ArtistDto> = emptyList()
)

@Serializable
data class ArtistDto(
    val id: String,
    val name: String = "未知艺术家",
    val albumCount: Int = 0,
    val coverArt: String? = null
)

@Serializable
data class ArtistDetailDto(
    val id: String,
    val name: String = "未知艺术家",
    val albumCount: Int = 0,
    val coverArt: String? = null,
    val album: List<AlbumDto> = emptyList()
)

@Serializable
data class PlaylistsDto(
    val playlist: List<PlaylistDto> = emptyList()
)

@Serializable
data class PlaylistDto(
    val id: String,
    val name: String = "",
    val comment: String? = null,
    val songCount: Int = 0,
    val duration: Long = 0L,
    val coverArt: String? = null,
    val entry: List<SongDto> = emptyList()
)

@Serializable
data class SearchResult3Dto(
    val artist: List<ArtistDto> = emptyList(),
    val album: List<AlbumDto> = emptyList(),
    val song: List<SongDto> = emptyList()
)

@Serializable
data class RandomSongsDto(
    val song: List<SongDto> = emptyList()
)

@Serializable
data class Starred2Dto(
    val artist: List<ArtistDto> = emptyList(),
    val album: List<AlbumDto> = emptyList(),
    val song: List<SongDto> = emptyList()
)

@Serializable
data class ReplayGainDto(
    val trackGain: Float? = null,
    val albumGain: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
    val baseGain: Float? = null
)

@Serializable
data class SongDto(
    val id: String,
    val title: String = "未知曲目",
    val artist: String = "未知艺术家",
    val artistId: String? = null,
    val album: String = "未知专辑",
    val albumId: String? = null,
    val track: Int? = null,
    val discNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val coverArt: String? = null,
    val duration: Long = 0L,
    val bitRate: Int? = null,
    val samplingRate: Int? = null,
    val bitDepth: Int? = null,
    val suffix: String? = null,
    val starred: String? = null,
    val playCount: Int? = null,
    val played: String? = null,
    val created: String? = null,
    val replayGain: ReplayGainDto? = null
)

@Serializable
data class PlainLyricsDto(
    val artist: String? = null,
    val title: String? = null,
    val value: String? = null
)

@Serializable
data class LyricsListDto(
    val structuredLyrics: List<StructuredLyricsDto> = emptyList()
)

@Serializable
data class StructuredLyricsDto(
    val displayArtist: String? = null,
    val displayTitle: String? = null,
    val lang: String? = null,
    val synced: Boolean = false,
    val offset: Long = 0L,
    val line: List<StructuredLyricLineDto> = emptyList()
)

@Serializable
data class StructuredLyricLineDto(
    val start: Long? = null,
    val value: String = ""
)
