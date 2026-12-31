package com.aiyu.findex.core.network

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpProgressMonitor
import com.jcraft.jsch.SftpStatVFS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Vector
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class SftpClientTest {

    @Test
    fun `escapeGlob escapes backslash star and question mark while preserving spaces and unicode`() {
        assertEquals("", SftpSession.escapeGlob(""))
        assertEquals("/plain/path/file.txt", SftpSession.escapeGlob("/plain/path/file.txt"))
        assertEquals("/dir/a\\*b.txt", SftpSession.escapeGlob("/dir/a*b.txt"))
        assertEquals("/dir/what\\?.txt", SftpSession.escapeGlob("/dir/what?.txt"))
        assertEquals("/dir/a\\\\b.txt", SftpSession.escapeGlob("/dir/a\\b.txt"))
        assertEquals("/dir/\\\\\\*\\?\\\\", SftpSession.escapeGlob("/dir/\\*?\\"))
        assertEquals(
            "/my folder/日本語 \\* \\? \\\\.txt",
            SftpSession.escapeGlob("/my folder/日本語 * ? \\.txt")
        )
    }

    @Test
    fun `SftpSession escapes globbing ChannelSftp calls and leaves mkdir unescaped`() {
        val calls = mutableListOf<Pair<String, String>>()
        val fakeChannel = object : ChannelSftp() {
            override fun ls(path: String): Vector<LsEntry> {
                calls += "ls" to path
                return Vector()
            }

            override fun stat(path: String): SftpATTRS? {
                calls += "stat" to path
                return null
            }

            override fun statVFS(path: String): SftpStatVFS {
                calls += "statVFS" to path
                throw UnsupportedOperationException("not supported")
            }

            override fun mkdir(path: String) {
                calls += "mkdir" to path
            }

            override fun rm(path: String) {
                calls += "rm" to path
            }

            override fun rmdir(path: String) {
                calls += "rmdir" to path
            }

            override fun rename(oldpath: String, newpath: String) {
                calls += "rename:old" to oldpath
                calls += "rename:new" to newpath
            }

            override fun get(src: String): InputStream {
                calls += "get" to src
                return ByteArrayInputStream("abc".toByteArray())
            }

            override fun get(src: String, monitor: SftpProgressMonitor?, skip: Long): InputStream {
                calls += "getOffset" to src
                return ByteArrayInputStream("abc".toByteArray())
            }

            override fun put(dst: String, mode: Int): OutputStream {
                calls += "put:$mode" to dst
                return ByteArrayOutputStream()
            }
        }

        val dummySession = JSch().getSession("u", "127.0.0.1", 22)
        val sftp = SftpSession(dummySession, fakeChannel, "/base*dir")

        val wildcardFile = "dir with space/a*b?c\\日本語.txt"
        val rawFull = "/base*dir/$wildcardFile"
        val escapedFull = SftpSession.escapeGlob(rawFull)
        val rawNew = "/base*dir/dest?name*.txt"
        val escapedNew = SftpSession.escapeGlob(rawNew)

        sftp.list(1L, wildcardFile)
        sftp.stat(1L, wildcardFile)
        runCatching { sftp.space() }
        sftp.mkdir(wildcardFile)
        runBlocking { sftp.createFile(wildcardFile) }
        sftp.delete(wildcardFile, isDirectory = false)
        sftp.delete(wildcardFile, isDirectory = true)
        sftp.rename(wildcardFile, "dest?name*.txt")
        runBlocking {
            sftp.read(wildcardFile) { it.readBytes() }
            sftp.write(wildcardFile) { it.write(byteArrayOf(1, 2)) }
        }
        sftp.openRandomAccess(1L, wildcardFile, knownSize = 3L) { sftp }.use { raf ->
            raf.readAt(0L, ByteArray(3), 0, 3)
        }

        val byOp = calls.toMap()
        assertEquals(escapedFull, byOp["ls"])
        assertEquals(escapedFull, byOp["stat"])
        assertEquals(SftpSession.escapeGlob("/base*dir"), byOp["statVFS"])
        // mkdir in JSch sends raw bytes directly without glob_remote or Util.unquote.
        assertEquals(rawFull, byOp["mkdir"])
        assertEquals(escapedFull, byOp["put:${ChannelSftp.APPEND}"])
        assertEquals(escapedFull, byOp["rm"])
        assertEquals(escapedFull, byOp["rmdir"])
        assertEquals(escapedFull, byOp["rename:old"])
        assertEquals(escapedNew, byOp["rename:new"])
        assertEquals(escapedFull, byOp["get"])
        assertEquals(escapedFull, byOp["put:${ChannelSftp.OVERWRITE}"])
        assertEquals(escapedFull, byOp["getOffset"])
    }

    @Test
    fun `MaxSessions 1 fallback serializes concurrent list and stat against active primary-channel streams`() {
        val activeOps = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val streamEntered = CountDownLatch(1)
        val releaseStream = CountDownLatch(1)
        val listStarted = CountDownLatch(1)

        fun recordOverlap(action: () -> Unit) {
            val now = activeOps.incrementAndGet()
            maxConcurrent.accumulateAndGet(now, ::maxOf)
            try {
                action()
            } finally {
                activeOps.decrementAndGet()
            }
        }

        val fakeChannel = object : ChannelSftp() {
            override fun get(src: String): InputStream {
                val now = activeOps.incrementAndGet()
                maxConcurrent.accumulateAndGet(now, ::maxOf)
                return object : InputStream() {
                    private var closed = false
                    override fun read(): Int = -1
                    override fun close() {
                        if (!closed) {
                            closed = true
                            activeOps.decrementAndGet()
                        }
                    }
                }
            }

            override fun put(dst: String, mode: Int): OutputStream {
                val now = activeOps.incrementAndGet()
                maxConcurrent.accumulateAndGet(now, ::maxOf)
                return object : OutputStream() {
                    private var closed = false
                    override fun write(b: Int) {}
                    override fun close() {
                        if (!closed) {
                            closed = true
                            activeOps.decrementAndGet()
                        }
                    }
                }
            }

            override fun ls(path: String): Vector<LsEntry> {
                recordOverlap {}
                return Vector()
            }

            override fun stat(path: String): SftpATTRS? {
                recordOverlap {}
                return null
            }
        }

        val dummySession = JSch().getSession("u", "127.0.0.1", 22)
        val sftp = SftpSession(dummySession, fakeChannel, "/")

        runBlocking {
            val reader = async(Dispatchers.IO) {
                sftp.read("video.mp4") {
                    streamEntered.countDown()
                    assertTrue(releaseStream.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(streamEntered.await(5, TimeUnit.SECONDS))

            val concurrentList = async(Dispatchers.IO) {
                listStarted.countDown()
                sftp.list(1L, "")
            }
            val concurrentStat = async(Dispatchers.IO) {
                sftp.stat(1L, "other.txt")
            }

            assertTrue(listStarted.await(5, TimeUnit.SECONDS))
            // Give list/stat time to contend on the lock while read stream is still active.
            Thread.sleep(60)
            assertEquals("primary channel must never see >1 active op", 1, maxConcurrent.get())
            assertEquals(1, activeOps.get())

            releaseStream.countDown()
            reader.await()
            concurrentList.await()
            concurrentStat.await()

            // Also verify fallback write serialization.
            val writeEntered = CountDownLatch(1)
            val releaseWrite = CountDownLatch(1)
            val writer = async(Dispatchers.IO) {
                sftp.write("upload.bin") {
                    writeEntered.countDown()
                    assertTrue(releaseWrite.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(writeEntered.await(5, TimeUnit.SECONDS))
            val statDuringWrite = async(Dispatchers.IO) { sftp.stat(1L, "upload.bin") }
            Thread.sleep(60)
            assertEquals(1, maxConcurrent.get())
            releaseWrite.countDown()
            writer.await()
            statDuringWrite.await()
        }

        assertEquals(1, maxConcurrent.get())
        assertEquals(0, activeOps.get())
    }

    @Test
    fun `MaxSessions 1 fallback fails fast on same-coroutine reentrant stream instead of deadlocking`() {
        val fakeChannel = object : ChannelSftp() {
            override fun get(src: String): InputStream = ByteArrayInputStream(ByteArray(0))
            override fun put(dst: String, mode: Int): OutputStream = ByteArrayOutputStream()
        }
        val dummySession = JSch().getSession("u", "127.0.0.1", 22)
        val sftp = SftpSession(dummySession, fakeChannel, "/")

        assertThrows(NetworkException::class.java) {
            runBlocking {
                sftp.read("a.txt") {
                    sftp.write("b.txt") { out -> out.write(1) }
                }
            }
        }
    }
}
