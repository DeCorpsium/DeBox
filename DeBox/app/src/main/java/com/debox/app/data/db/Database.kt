package com.debox.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import com.debox.app.data.Playlist
import com.debox.app.data.Track
import kotlinx.coroutines.flow.Flow
import java.io.File

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey val email: String,
    val displayName: String,
    val salt: String,
    val hash: String,
    val createdAt: Long,
    /** "email" or "google" */
    val provider: String = "email",
    val photoUrl: String? = null,
)

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationSec: Int,
    val filePath: String?,
    val artPath: String?,
    val sizeBytes: Long,
    val addedAt: Long,
) {
    fun toTrack() = Track(
        id = id,
        title = title,
        artist = artist,
        artworkUrl = artPath?.takeIf { File(it).exists() }?.let { "file://$it" } ?: artworkUrl,
        durationSec = durationSec,
    )
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val owner: String,
    val artworkUrl: String?,
    val artPath: String?,
    val addedAt: Long,
) {
    fun toPlaylist(count: Int) = Playlist(
        id = id,
        name = name,
        owner = owner,
        artworkUrl = artPath?.takeIf { File(it).exists() }?.let { "file://$it" } ?: artworkUrl,
        trackCount = count,
    )
}

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    indices = [Index("trackId")],
)
data class PlaylistTrackRef(
    val playlistId: String,
    val trackId: String,
    val position: Int,
)

data class PlaylistWithProgress(
    @Embedded val playlist: PlaylistEntity,
    val downloaded: Int,
    val total: Int,
) {
    val isComplete get() = total > 0 && downloaded >= total
}

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun find(email: String): UserEntity?

    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    fun observe(email: String): Flow<UserEntity?>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(user: UserEntity)

    @Update
    suspend fun update(user: UserEntity)
}

private const val PLAYLIST_PROGRESS_SELECT = """
    SELECT p.*,
      (SELECT COUNT(*) FROM playlist_tracks r JOIN tracks t ON t.id = r.trackId
         WHERE r.playlistId = p.id AND t.filePath IS NOT NULL) AS downloaded,
      (SELECT COUNT(*) FROM playlist_tracks r WHERE r.playlistId = p.id) AS total
    FROM playlists p
"""

@Dao
interface LibraryDao {
    @Query("$PLAYLIST_PROGRESS_SELECT ORDER BY p.addedAt DESC")
    fun observePlaylists(): Flow<List<PlaylistWithProgress>>

    @Query("$PLAYLIST_PROGRESS_SELECT WHERE p.id = :id")
    fun observePlaylist(id: String): Flow<PlaylistWithProgress?>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun getPlaylist(id: String): PlaylistEntity?

    @Query(
        """SELECT t.* FROM tracks t JOIN playlist_tracks r ON r.trackId = t.id
           WHERE r.playlistId = :id ORDER BY r.position"""
    )
    fun observePlaylistTracks(id: String): Flow<List<TrackEntity>>

    @Query(
        """SELECT t.* FROM tracks t JOIN playlist_tracks r ON r.trackId = t.id
           WHERE r.playlistId = :id ORDER BY r.position"""
    )
    suspend fun getPlaylistTracks(id: String): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE filePath IS NOT NULL ORDER BY addedAt DESC")
    fun observeDownloadedTracks(): Flow<List<TrackEntity>>

    @Query("SELECT id FROM tracks WHERE filePath IS NOT NULL")
    fun observeDownloadedIds(): Flow<List<String>>

    @Query("SELECT * FROM tracks WHERE id IN (:ids)")
    suspend fun getTracks(ids: List<String>): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTracksIgnore(tracks: List<TrackEntity>)

    @Query("UPDATE tracks SET filePath = :path, artPath = :artPath, sizeBytes = :size WHERE id = :id")
    suspend fun updateTrackFile(id: String, path: String?, artPath: String?, size: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRefs(refs: List<PlaylistTrackRef>)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :id")
    suspend fun maxPosition(id: String): Int

    @Query("SELECT trackId FROM playlist_tracks WHERE playlistId = :id")
    fun observePlaylistTrackIds(id: String): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun refCount(playlistId: String, trackId: String): Int

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun deleteRef(playlistId: String, trackId: String)

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun getTrack(id: String): TrackEntity?

    /** Removes a track from every playlist except your own (Liked songs and playlists you made). */
    @Query("DELETE FROM playlist_tracks WHERE trackId = :trackId AND playlistId != '__liked__' AND playlistId NOT LIKE 'user:%'")
    suspend fun deleteRefsExceptUser(trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :id")
    suspend fun deleteRefs(id: String)

    @Query("DELETE FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun deleteRefsForTrack(trackId: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: String)

    @Query("SELECT * FROM tracks WHERE id NOT IN (SELECT trackId FROM playlist_tracks)")
    suspend fun orphanTracks(): List<TrackEntity>

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteTracks(ids: List<String>)

    @Query("SELECT * FROM playlists")
    suspend fun allPlaylists(): List<PlaylistEntity>

    @Query("DELETE FROM playlist_tracks")
    suspend fun clearRefs()

    @Query("DELETE FROM playlists")
    suspend fun clearPlaylists()

    @Query("DELETE FROM tracks")
    suspend fun clearTracks()
}

@Database(
    entities = [UserEntity::class, TrackEntity::class, PlaylistEntity::class, PlaylistTrackRef::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun libraryDao(): LibraryDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "debox.db")
                .fallbackToDestructiveMigration()
                .build()
    }
}
