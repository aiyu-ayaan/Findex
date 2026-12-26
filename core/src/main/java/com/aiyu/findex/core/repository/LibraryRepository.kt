package com.aiyu.findex.core.repository

import com.aiyu.findex.core.db.BookmarkDao
import com.aiyu.findex.core.db.BookmarkEntity
import com.aiyu.findex.core.db.RecentFileDao
import com.aiyu.findex.core.db.RecentFileEntity
import com.aiyu.findex.core.db.RecentFolderEntity
import com.aiyu.findex.core.model.Bookmark
import com.aiyu.findex.core.model.RecentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Bookmarked folders and recently opened files, stored in SQLite. */
@Singleton
class LibraryRepository @Inject constructor(
    private val bookmarkDao: BookmarkDao,
    private val recentFileDao: RecentFileDao
) {
    val bookmarks: Flow<List<Bookmark>> = bookmarkDao.observeAll().map { list -> list.map { Bookmark(it.path, it.name) } }

    // Twice the limit is read because files deleted since, or on a removed card, are left out.
    fun recentFiles(limit: Int = 10): Flow<List<RecentFile>> = recentFileDao.observeRecent(limit * 2).map { list ->
        list.filter { File(it.path).isFile }.take(limit).map { RecentFile(it.path, it.name, it.size, it.openedAt) }
    }.flowOn(Dispatchers.IO)

    /** Folders the user stayed in, newest first. */
    fun recentFolders(limit: Int): Flow<List<Bookmark>> =
        recentFileDao.observeRecentFolders(limit * 2).map { list ->
            list.filter { File(it.path).isDirectory }.take(limit).map { Bookmark(it.path, it.name) }
        }.flowOn(Dispatchers.IO)

    suspend fun recordFolder(folder: File) {
        recentFileDao.upsertFolder(RecentFolderEntity(path = folder.absolutePath, name = folder.name))
        recentFileDao.trimFolders(keep = 20)
    }

    fun isBookmarked(path: String): Flow<Boolean> = bookmarkDao.observeIsBookmarked(path)

    suspend fun toggleBookmark(path: String, name: String, bookmarked: Boolean) {
        if (bookmarked) bookmarkDao.delete(path)
        else bookmarkDao.insert(BookmarkEntity(path = path, name = name))
    }

    suspend fun removeBookmark(path: String) = bookmarkDao.delete(path)

    suspend fun recordOpened(file: File) {
        recentFileDao.upsert(RecentFileEntity(path = file.absolutePath, name = file.name, size = file.length()))
        recentFileDao.trim(keep = 50)
    }

    suspend fun forget(paths: List<String>) = recentFileDao.delete(paths)
}
