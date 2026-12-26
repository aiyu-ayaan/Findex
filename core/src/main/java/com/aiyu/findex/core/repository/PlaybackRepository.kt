package com.aiyu.findex.core.repository

import com.aiyu.findex.core.db.PlaybackDao
import com.aiyu.findex.core.db.PlaybackPositionEntity
import javax.inject.Inject
import javax.inject.Singleton

/** Where each media file was left. */
@Singleton
class PlaybackRepository @Inject constructor(private val dao: PlaybackDao) {
    /** Where to start [path]: the saved position, or 0. */
    suspend fun startPosition(path: String): Long = dao.position(path) ?: 0L

    /** Remembers [positionMs], or forgets the file when there is nothing worth resuming. */
    suspend fun save(path: String, positionMs: Long, durationMs: Long) {
        if (isWorthResuming(positionMs, durationMs)) {
            dao.upsertPosition(PlaybackPositionEntity(path, positionMs))
            dao.trimPositions(KEEP)
        } else {
            dao.clearPosition(path)
        }
    }

    companion object {
        private const val KEEP = 500
        private const val EDGE_MS = 5_000L

        /** Not in the first or last seconds: those start over. An unknown duration (<= 0) only checks the start. */
        fun isWorthResuming(positionMs: Long, durationMs: Long): Boolean =
            positionMs >= EDGE_MS && (durationMs <= 0 || positionMs < durationMs - EDGE_MS)
    }
}
