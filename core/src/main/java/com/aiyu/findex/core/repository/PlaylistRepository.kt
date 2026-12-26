package com.aiyu.findex.core.repository

import com.aiyu.findex.core.db.PlaybackDao
import com.aiyu.findex.core.db.PlaylistItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class Playlist(val id: Long, val name: String, val count: Int)

/** Named lists of local audio files. Moves and renames inside the app keep the entries valid (PathIndexDao). */
@Singleton
class PlaylistRepository @Inject constructor(private val dao: PlaybackDao) {
    fun playlists(): Flow<List<Playlist>> = dao.observePlaylists().map { rows -> rows.map { Playlist(it.id, it.name, it.count) } }

    /** Every track, also those whose file is gone, so the user can remove them. */
    fun tracks(id: Long): Flow<List<Track>> =
        dao.observeTracks(id).map { paths -> paths.map { Track(it, File(it).isFile) } }.flowOn(Dispatchers.IO)

    data class Track(val path: String, val exists: Boolean)

    suspend fun create(name: String, paths: List<String> = emptyList()): Long = dao.createPlaylist(name.trim(), paths)
    suspend fun rename(id: Long, name: String) = dao.renamePlaylist(id, name.trim())
    suspend fun delete(id: Long) = dao.deletePlaylist(id)

    /** Files already in the playlist are kept once. */
    suspend fun add(id: Long, paths: List<String>) = dao.insertTracks(paths.map { PlaylistItemEntity(playlistId = id, path = it) })
    suspend fun remove(id: Long, path: String) = dao.removeTrack(id, path)
}
