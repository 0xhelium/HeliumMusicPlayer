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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    val playCount: Int = 0,
    val lastPlayedMs: Long? = null,
    val createdMs: Long? = null,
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

@Entity(tableName = "play_history")
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: String?,
    val artistId: String?,
    val sourceId: String,
    val sourceName: String,
    val coverArtUrl: String?,
    val coverArtKey: String?,
    val playedAtMs: Long,
    val listenedMs: Long
)

@Entity(tableName = "lyric_translations")
data class LyricTranslationEntity(
    @PrimaryKey val trackId: String,
    val translatedLinesJson: String,
    val updatedAtMs: Long
)

@Entity(tableName = "track_resumes")
data class TrackResumeEntity(
    @PrimaryKey val trackId: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long
)

@Entity(tableName = "track_mood_tags")
data class TrackMoodTagEntity(
    @PrimaryKey val trackId: String,
    val moodTagsCsv: String,
    val updatedAtMs: Long
)

@Entity(tableName = "track_metadata_enrichment")
data class TrackMetadataEnrichmentEntity(
    @PrimaryKey val trackId: String,
    val coverUrl: String? = null,
    val lyricsLrc: String? = null,
    val lyricsPlain: String? = null,
    val sourceName: String? = null,
    val updatedAtMs: Long
)

@Entity(tableName = "artist_metadata_enrichment")
data class ArtistMetadataEnrichmentEntity(
    @PrimaryKey val artistKey: String,
    val artistName: String,
    val avatarUrl: String? = null,
    val bio: String? = null,
    val sourceName: String? = null,
    val updatedAtMs: Long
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

    // Listening history for stats, streaks, and smart rediscovery
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlayHistory(entry: PlayHistoryEntity): Long

    @Query("UPDATE play_history SET listenedMs = :listenedMs WHERE id = :id")
    suspend fun updatePlayHistoryListenedMs(id: Long, listenedMs: Long)

    @Query("SELECT * FROM play_history ORDER BY playedAtMs DESC LIMIT :limit")
    fun observeRecentPlayHistory(limit: Int = 2000): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history WHERE playedAtMs >= :sinceMs ORDER BY playedAtMs DESC")
    suspend fun getPlayHistorySince(sinceMs: Long): List<PlayHistoryEntity>

    // AI bilingual lyric translation cache
    @Query("SELECT * FROM lyric_translations WHERE trackId = :trackId")
    suspend fun getLyricTranslation(trackId: String): LyricTranslationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyricTranslation(entity: LyricTranslationEntity)

    // Long-audio resume positions
    @Query("SELECT * FROM track_resumes WHERE trackId = :trackId")
    suspend fun getTrackResume(trackId: String): TrackResumeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrackResume(entity: TrackResumeEntity)

    @Query("DELETE FROM track_resumes WHERE trackId = :trackId")
    suspend fun deleteTrackResume(trackId: String)

    // Local AI mood / scene tags
    @Query("SELECT * FROM track_mood_tags")
    fun observeAllMoodTags(): Flow<List<TrackMoodTagEntity>>

    @Query("SELECT * FROM track_mood_tags")
    suspend fun getAllMoodTags(): List<TrackMoodTagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMoodTags(items: List<TrackMoodTagEntity>)

    @Query("DELETE FROM track_mood_tags WHERE trackId = :trackId")
    suspend fun deleteMoodTagForTrack(trackId: String)

    @Query("DELETE FROM track_mood_tags")
    suspend fun clearAllMoodTags()

    // Public API metadata enrichment cache (covers, lyrics, artist avatars & bios)
    @Query("SELECT * FROM track_metadata_enrichment WHERE trackId = :trackId")
    suspend fun getTrackMetadata(trackId: String): TrackMetadataEnrichmentEntity?

    @Query("SELECT * FROM track_metadata_enrichment")
    suspend fun getAllTrackMetadata(): List<TrackMetadataEnrichmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrackMetadata(entity: TrackMetadataEnrichmentEntity)

    @Query("DELETE FROM track_metadata_enrichment WHERE trackId = :trackId")
    suspend fun deleteTrackMetadata(trackId: String)

    @Query("DELETE FROM track_metadata_enrichment")
    suspend fun clearAllTrackMetadata()

    @Query("SELECT * FROM artist_metadata_enrichment")
    fun observeAllArtistMetadata(): Flow<List<ArtistMetadataEnrichmentEntity>>

    @Query("SELECT * FROM artist_metadata_enrichment WHERE artistKey = :artistKey")
    suspend fun getArtistMetadata(artistKey: String): ArtistMetadataEnrichmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtistMetadata(entity: ArtistMetadataEnrichmentEntity)

    @Query("DELETE FROM artist_metadata_enrichment WHERE artistKey = :artistKey")
    suspend fun deleteArtistMetadata(artistKey: String)

    @Query("DELETE FROM artist_metadata_enrichment")
    suspend fun clearAllArtistMetadata()
}

@Database(
    entities = [
        CachedTrackEntity::class,
        CachedAlbumEntity::class,
        CachedArtistEntity::class,
        CachedPlaylistEntity::class,
        LocalFavoriteEntity::class,
        OfflineTrackEntity::class,
        PlayHistoryEntity::class,
        LyricTranslationEntity::class,
        TrackResumeEntity::class,
        TrackMoodTagEntity::class,
        TrackMetadataEnrichmentEntity::class,
        ArtistMetadataEnrichmentEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class HeliumDatabase : RoomDatabase() {
    abstract fun libraryCacheDao(): LibraryCacheDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cached_tracks ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE cached_tracks ADD COLUMN lastPlayedMs INTEGER")
                db.execSQL("ALTER TABLE cached_tracks ADD COLUMN createdMs INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS play_history (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        trackId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        artist TEXT NOT NULL,
                        album TEXT NOT NULL,
                        albumId TEXT,
                        artistId TEXT,
                        sourceId TEXT NOT NULL,
                        sourceName TEXT NOT NULL,
                        coverArtUrl TEXT,
                        coverArtKey TEXT,
                        playedAtMs INTEGER NOT NULL,
                        listenedMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS lyric_translations (
                        trackId TEXT PRIMARY KEY NOT NULL,
                        translatedLinesJson TEXT NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS track_resumes (
                        trackId TEXT PRIMARY KEY NOT NULL,
                        positionMs INTEGER NOT NULL,
                        durationMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS track_mood_tags (
                        trackId TEXT PRIMARY KEY NOT NULL,
                        moodTagsCsv TEXT NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS track_metadata_enrichment (
                        trackId TEXT PRIMARY KEY NOT NULL,
                        coverUrl TEXT,
                        lyricsLrc TEXT,
                        lyricsPlain TEXT,
                        sourceName TEXT,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS artist_metadata_enrichment (
                        artistKey TEXT PRIMARY KEY NOT NULL,
                        artistName TEXT NOT NULL,
                        avatarUrl TEXT,
                        bio TEXT,
                        sourceName TEXT,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun create(context: Context): HeliumDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                HeliumDatabase::class.java,
                "helium_music.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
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
        playCount = playCount,
        lastPlayedMs = lastPlayedMs,
        createdMs = createdMs,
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
        replayGainPeak = replayGainPeak,
        playCount = playCount,
        lastPlayedMs = lastPlayedMs,
        createdMs = createdMs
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
