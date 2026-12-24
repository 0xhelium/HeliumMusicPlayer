package com.helium.musicplayer.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.helium.musicplayer.core.model.Album
import com.helium.musicplayer.core.model.Artist
import com.helium.musicplayer.core.model.Playlist
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_tracks")
data class CachedTrackEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val sourceType: String,
    val sourceName: String,
    val remoteId: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String?,
    val artistId: String?,
    val durationMs: Long,
    val trackNumber: Int?,
    val discNumber: Int?,
    val year: Int?,
    val genre: String?,
    val bitRateKbps: Int?,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
    val suffix: String?,
    val streamUrl: String,
    val coverArtUrl: String?,
    val coverArtKey: String?,
    val isStarred: Boolean,
    val localFilePath: String?,
    val replayGainTrackDb: Float?,
    val replayGainAlbumDb: Float?,
    val replayGainPeak: Float?,
    val cachedAt: Long
)

@Entity(tableName = "cached_albums")
data class CachedAlbumEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val sourceType: String,
    val sourceName: String,
    val remoteId: String,
    val title: String,
    val artist: String,
    val artistId: String?,
    val year: Int?,
    val songCount: Int,
    val durationMs: Long,
    val coverArtUrl: String?,
    val coverArtKey: String?,
    val cachedAt: Long
)

@Entity(tableName = "cached_artists")
data class CachedArtistEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val sourceType: String,
    val sourceName: String,
    val remoteId: String,
    val name: String,
    val albumCount: Int,
    val coverArtUrl: String?,
    val coverArtKey: String?,
    val cachedAt: Long
)

@Entity(tableName = "cached_playlists")
data class CachedPlaylistEntity(
    @PrimaryKey val id: String,
    val sourceId: String,
    val sourceType: String,
    val sourceName: String,
    val remoteId: String,
    val name: String,
    val songCount: Int,
    val durationMs: Long,
    val coverArtUrl: String?,
    val coverArtKey: String?,
    val comment: String?,
    val cachedAt: Long
)

@Entity(tableName = "local_favorites")
data class LocalFavoriteEntity(
    @PrimaryKey val trackId: String,
    val addedAt: Long
)

@Entity(tableName = "offline_tracks")
data class OfflineTrackEntity(
    @PrimaryKey val trackId: String,
    val sourceId: String,
    val title: String,
    val artist: String,
    val album: String,
    val localPath: String,
    val fileSizeBytes: Long,
    val downloadedAt: Long
)

@Dao
interface LibraryCacheDao {
    @Query("SELECT * FROM cached_tracks WHERE sourceId IN (:sourceIds) ORDER BY cachedAt DESC")
    suspend fun getTracks(sourceIds: List<String>): List<CachedTrackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(items: List<CachedTrackEntity>)

    @Query("DELETE FROM cached_tracks WHERE sourceId = :sourceId")
    suspend fun deleteTracksForSource(sourceId: String)

    @Query("UPDATE cached_tracks SET isStarred = :starred WHERE id = :trackId")
    suspend fun updateTrackStarred(trackId: String, starred: Boolean)

    @Query("SELECT * FROM cached_albums WHERE sourceId IN (:sourceIds) ORDER BY cachedAt DESC")
    suspend fun getAlbums(sourceIds: List<String>): List<CachedAlbumEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlbums(items: List<CachedAlbumEntity>)

    @Query("DELETE FROM cached_albums WHERE sourceId = :sourceId")
    suspend fun deleteAlbumsForSource(sourceId: String)

    @Query("SELECT * FROM cached_artists WHERE sourceId IN (:sourceIds) ORDER BY name COLLATE NOCASE ASC")
    suspend fun getArtists(sourceIds: List<String>): List<CachedArtistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtists(items: List<CachedArtistEntity>)

    @Query("DELETE FROM cached_artists WHERE sourceId = :sourceId")
    suspend fun deleteArtistsForSource(sourceId: String)

    @Query("SELECT * FROM cached_playlists WHERE sourceId IN (:sourceIds) ORDER BY name COLLATE NOCASE ASC")
    suspend fun getPlaylists(sourceIds: List<String>): List<CachedPlaylistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylists(items: List<CachedPlaylistEntity>)

    @Query("DELETE FROM cached_playlists WHERE sourceId = :sourceId")
    suspend fun deletePlaylistsForSource(sourceId: String)

    // Local favorites persistence
    @Query("SELECT trackId FROM local_favorites")
    suspend fun getAllLocalFavoriteIds(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addLocalFavorite(entity: LocalFavoriteEntity)

    @Query("DELETE FROM local_favorites WHERE trackId = :trackId")
    suspend fun removeLocalFavorite(trackId: String)

    // Offline downloaded tracks
    @Query("SELECT * FROM offline_tracks ORDER BY downloadedAt DESC")
    fun observeOfflineTracks(): Flow<List<OfflineTrackEntity>>

    @Query("SELECT * FROM offline_tracks")
    suspend fun getAllOfflineTracks(): List<OfflineTrackEntity>

    @Query("SELECT * FROM offline_tracks WHERE trackId = :trackId")
    suspend fun getOfflineTrack(trackId: String): OfflineTrackEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOfflineTrack(entity: OfflineTrackEntity)

    @Query("DELETE FROM offline_tracks WHERE trackId = :trackId")
    suspend fun deleteOfflineTrack(trackId: String)

    @Query("DELETE FROM offline_tracks")
    suspend fun clearAllOfflineTracks()
}

@Database(
    entities = [
        CachedTrackEntity::class,
        CachedAlbumEntity::class,
        CachedArtistEntity::class,
        CachedPlaylistEntity::class,
        LocalFavoriteEntity::class,
        OfflineTrackEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class HeliumDatabase : RoomDatabase() {
    abstract fun libraryCacheDao(): LibraryCacheDao

    companion object {
        fun create(context: Context): HeliumDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                HeliumDatabase::class.java,
                "helium_music.db"
            ).fallbackToDestructiveMigration(dropAllTables = true).build()
        }
    }
}

fun Track.toCachedEntity(now: Long = System.currentTimeMillis()): CachedTrackEntity =
    CachedTrackEntity(
        id = id,
        sourceId = sourceId,
        sourceType = sourceType.name,
        sourceName = sourceName,
        remoteId = remoteId,
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        artistId = artistId,
        durationMs = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        year = year,
        genre = genre,
        bitRateKbps = bitRateKbps,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        suffix = suffix,
        streamUrl = streamUrl,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey,
        isStarred = isStarred,
        localFilePath = localFilePath,
        replayGainTrackDb = replayGainTrackDb,
        replayGainAlbumDb = replayGainAlbumDb,
        replayGainPeak = replayGainPeak,
        cachedAt = now
    )

fun CachedTrackEntity.toDomain(offlineMap: Map<String, String> = emptyMap()): Track =
    Track(
        id = id,
        sourceId = sourceId,
        sourceType = runCatching { SourceType.valueOf(sourceType) }.getOrDefault(SourceType.NAVIDROME),
        sourceName = sourceName,
        remoteId = remoteId,
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        artistId = artistId,
        durationMs = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        year = year,
        genre = genre,
        bitRateKbps = bitRateKbps,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        suffix = suffix,
        streamUrl = streamUrl,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey,
        isStarred = isStarred,
        localFilePath = localFilePath,
        offlineFilePath = offlineMap[id],
        replayGainTrackDb = replayGainTrackDb,
        replayGainAlbumDb = replayGainAlbumDb,
        replayGainPeak = replayGainPeak
    )

fun Album.toCachedEntity(now: Long = System.currentTimeMillis()): CachedAlbumEntity =
    CachedAlbumEntity(
        id = id,
        sourceId = sourceId,
        sourceType = sourceType.name,
        sourceName = sourceName,
        remoteId = remoteId,
        title = title,
        artist = artist,
        artistId = artistId,
        year = year,
        songCount = songCount,
        durationMs = durationMs,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey,
        cachedAt = now
    )

fun CachedAlbumEntity.toDomain(): Album =
    Album(
        id = id,
        sourceId = sourceId,
        sourceType = runCatching { SourceType.valueOf(sourceType) }.getOrDefault(SourceType.NAVIDROME),
        sourceName = sourceName,
        remoteId = remoteId,
        title = title,
        artist = artist,
        artistId = artistId,
        year = year,
        songCount = songCount,
        durationMs = durationMs,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey
    )

fun Artist.toCachedEntity(now: Long = System.currentTimeMillis()): CachedArtistEntity =
    CachedArtistEntity(
        id = id,
        sourceId = sourceId,
        sourceType = sourceType.name,
        sourceName = sourceName,
        remoteId = remoteId,
        name = name,
        albumCount = albumCount,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey,
        cachedAt = now
    )

fun CachedArtistEntity.toDomain(): Artist =
    Artist(
        id = id,
        sourceId = sourceId,
        sourceType = runCatching { SourceType.valueOf(sourceType) }.getOrDefault(SourceType.NAVIDROME),
        sourceName = sourceName,
        remoteId = remoteId,
        name = name,
        albumCount = albumCount,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey
    )

fun Playlist.toCachedEntity(now: Long = System.currentTimeMillis()): CachedPlaylistEntity =
    CachedPlaylistEntity(
        id = id,
        sourceId = sourceId,
        sourceType = sourceType.name,
        sourceName = sourceName,
        remoteId = remoteId,
        name = name,
        songCount = songCount,
        durationMs = durationMs,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey,
        comment = comment,
        cachedAt = now
    )

fun CachedPlaylistEntity.toDomain(): Playlist =
    Playlist(
        id = id,
        sourceId = sourceId,
        sourceType = runCatching { SourceType.valueOf(sourceType) }.getOrDefault(SourceType.NAVIDROME),
        sourceName = sourceName,
        remoteId = remoteId,
        name = name,
        songCount = songCount,
        durationMs = durationMs,
        coverArtUrl = coverArtUrl,
        coverArtKey = coverArtKey,
        comment = comment
    )
