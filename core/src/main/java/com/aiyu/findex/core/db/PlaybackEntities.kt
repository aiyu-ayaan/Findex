package com.aiyu.findex.core.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Where playback of a file stopped, so it can resume there. */
@Entity(tableName = "playback_positions")
data class PlaybackPositionEntity(
    @PrimaryKey val path: String,
    val positionMs: Long,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** One track of a playlist; [id] order is play order. */
@Entity(
    tableName = "playlist_items",
    indices = [Index(value = ["playlistId", "path"], unique = true)],
    foreignKeys = [ForeignKey(entity = PlaylistEntity::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE)]
)
data class PlaylistItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val path: String
)

data class PlaylistSummary(val id: Long, val name: String, val count: Int)

@Dao
interface PlaybackDao {
    @Query("SELECT positionMs FROM playback_positions WHERE path = :path")
    suspend fun position(path: String): Long?

    @Upsert
    suspend fun upsertPosition(position: PlaybackPositionEntity)

    @Query("DELETE FROM playback_positions WHERE path = :path")
    suspend fun clearPosition(path: String)

    @Query("DELETE FROM playback_positions WHERE path NOT IN (SELECT path FROM playback_positions ORDER BY updatedAt DESC LIMIT :keep)")
    suspend fun trimPositions(keep: Int)

    @Query("SELECT p.id, p.name, COUNT(i.id) AS count FROM playlists p LEFT JOIN playlist_items i ON i.playlistId = p.id GROUP BY p.id ORDER BY p.createdAt")
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query("SELECT path FROM playlist_items WHERE playlistId = :playlistId ORDER BY id")
    fun observeTracks(playlistId: Long): Flow<List<String>>

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun insertTracks(items: List<PlaylistItemEntity>)

    @Query("DELETE FROM playlist_items WHERE playlistId = :playlistId AND path = :path")
    suspend fun removeTrack(playlistId: Long, path: String)

    @Transaction
    suspend fun createPlaylist(name: String, paths: List<String>): Long {
        val id = insertPlaylist(PlaylistEntity(name = name))
        insertTracks(paths.map { PlaylistItemEntity(playlistId = id, path = it) })
        return id
    }
}
