package com.aiyu.findex.core.operation

import com.aiyu.findex.core.db.TrashDao
import com.aiyu.findex.core.db.TrashEntity
import com.aiyu.findex.core.model.FailureReason
import com.aiyu.findex.core.model.FileOperationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class FileOperationExecutorTrashTest {

    @get:Rule val tmp = TemporaryFolder()

    private class FakeTrashDao : TrashDao {
        private var nextId = 1L
        val rows = linkedMapOf<Long, TrashEntity>()

        override fun observeAll(): Flow<List<TrashEntity>> = emptyFlow()
        override suspend fun all(): List<TrashEntity> = rows.values.toList()
        override suspend fun byIds(ids: List<Long>): List<TrashEntity> = ids.mapNotNull { rows[it] }
        override suspend fun idsInBatch(batchId: String): List<Long> = rows.filterValues { it.batchId == batchId }.keys.toList()
        override suspend fun olderThan(before: Long): List<TrashEntity> = rows.values.filter { it.deletedAt < before }
        override suspend fun insert(entry: TrashEntity): Long {
            val id = nextId++
            rows[id] = entry.copy(id = id)
            return id
        }
        override suspend fun delete(id: Long) { rows.remove(id) }
        override suspend fun deleteByTrashPathsChunk(paths: List<String>) {
            rows.entries.removeAll { it.value.trashPath in paths }
        }
    }

    @Test fun selectTrashRootPrefersLongestMatchingRoot() {
        val roots = listOf("/storage/emulated/0", "/storage/emulated/0/SubVol", "/storage/ABCD-1234")
        assertEquals("/storage/emulated/0/SubVol", selectTrashRoot(roots, File("/storage/emulated/0/SubVol/a.txt")))
        assertEquals("/storage/ABCD-1234", selectTrashRoot(roots, File("/storage/ABCD-1234/DCIM/p.jpg")))
        assertEquals("/storage/emulated/0", selectTrashRoot(roots, File("/other/path/x.txt")))
    }

    @Test fun selectTrashRootThrowsIOExceptionWhenNoRootsAvailable() {
        assertThrows(IOException::class.java) {
            selectTrashRoot(emptyList(), File("/storage/emulated/0/a.txt"))
        }
    }

    @Test fun trashCleanupDeletesDbRowOnIOException() = runBlocking {
        val dao = FakeTrashDao()
        val src = tmp.newFile("report.pdf").apply { writeText("data") }
        val target = File(tmp.root, "bin/report.pdf")

        val thrown = assertThrows(IOException::class.java) {
            runBlocking {
                moveToTrashWithCleanup(dao, src, target, size = 4L, batchId = "op1") {
                    target.parentFile?.mkdirs()
                    target.writeText("partial")
                    throw IOException("cross-volume failure")
                }
            }
        }
        assertEquals("cross-volume failure", thrown.message)
        assertTrue("Orphan DB row must be removed on IOException", dao.rows.isEmpty())
        assertFalse("Partial target should be cleaned when src still exists", target.exists())
        assertTrue("Source file must remain intact", src.exists())
    }

    @Test fun trashCleanupDeletesDbRowOnCancellationException() {
        val dao = FakeTrashDao()
        val src = tmp.newFile("movie.mp4").apply { writeText("video") }
        val target = File(tmp.root, "bin/movie.mp4")

        val job = Job()
        assertThrows(CancellationException::class.java) {
            runBlocking(job) {
                moveToTrashWithCleanup(dao, src, target, size = 5L, batchId = "op2") {
                    job.cancel("user cancelled")
                    throw CancellationException("user cancelled")
                }
            }
        }
        assertTrue("Orphan DB row must be removed even when coroutine is cancelled", dao.rows.isEmpty())
    }

    @Test fun trashCleanupDeletesRowWhenMoveReturnsFalseAndTargetMissing() = runBlocking {
        val dao = FakeTrashDao()
        val src = tmp.newFile("locked.txt").apply { writeText("x") }
        val target = File(tmp.root, "bin/locked.txt")

        val ex = assertThrows(FileOperationException::class.java) {
            runBlocking {
                moveToTrashWithCleanup(dao, src, target, size = 1L, batchId = "op3") { false }
            }
        }
        assertEquals(FailureReason.ACCESS_DENIED, ex.reason)
        assertTrue(dao.rows.isEmpty())
    }

    @Test fun trashCleanupKeepsRowWhenMoveReturnsFalseButTargetExists() = runBlocking {
        val dao = FakeTrashDao()
        val src = tmp.newFile("partial_remove.txt").apply { writeText("x") }
        val target = File(tmp.root, "bin/partial_remove.txt")

        val ex = assertThrows(FileOperationException::class.java) {
            runBlocking {
                moveToTrashWithCleanup(dao, src, target, size = 1L, batchId = "op4") {
                    target.parentFile?.mkdirs()
                    target.writeText("x")
                    false
                }
            }
        }
        assertEquals(FailureReason.ACCESS_DENIED, ex.reason)
        assertEquals(1, dao.rows.size)
    }
}
