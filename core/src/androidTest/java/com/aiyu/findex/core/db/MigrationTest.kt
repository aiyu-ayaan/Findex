package com.aiyu.findex.core.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Upgrading from v9 (Findex Link) must drop its data, keep other servers, and add sync_jobs. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val name = "migration-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FindexDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory()
    )

    @Test fun v11ToV12KeepsRecentsAndAddsPlaylists() {
        helper.createDatabase(name, 11).use { db ->
            db.execSQL("INSERT INTO recent_files (path, name, size, openedAt) VALUES ('/a.mp3', 'a.mp3', 1, 1)")
        }
        helper.runMigrationsAndValidate(name, 12, true).use { db ->
            db.query("SELECT path FROM recent_files").use { assertEquals(1, it.count) }
            db.query("SELECT * FROM playlists").use { assertEquals(0, it.count) }
        }
    }

    /** Renaming a folder carries the playlist tracks and playback positions below it. */
    @Test fun movesKeepPlaylistsAndPositions() = kotlinx.coroutines.runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, FindexDatabase::class.java).build()
        try {
            val dao = db.playbackDao()
            val id = dao.createPlaylist("Mix", listOf("/m/a.mp3", "/m/b.mp3"))
            dao.upsertPosition(PlaybackPositionEntity("/m/a.mp3", 5000))
            db.pathIndexDao().onMoved("/m", "/n")
            assertEquals(listOf("/n/a.mp3", "/n/b.mp3"), dao.observeTracks(id).first())
            assertEquals(5000L, dao.position("/n/a.mp3"))
        } finally {
            db.close()
        }
    }

    @Test fun v9ToV11DropsLinkKeepsShares() {
        helper.createDatabase(name, 9).use { db ->
            db.execSQL("INSERT INTO link_peers (id, name, platform, tokenInCipher, createdAt) VALUES ('ab', 'PC', 'windows', 'x', 1)")
            db.execSQL("INSERT INTO network_servers (id, name, host, share, username, domain, passwordCipher, createdAt, protocol, port, rememberPassword) VALUES (1, 'pc', '10.0.0.2', '', 'ab', '', 'x', 1, 'FINDEX', 47100, 1)")
            db.execSQL("INSERT INTO network_servers (id, name, host, share, username, domain, passwordCipher, createdAt, protocol, port, rememberPassword) VALUES (2, 'nas', '10.0.0.3', 'media', '', '', NULL, 1, 'SMB', 0, 1)")
        }
        helper.runMigrationsAndValidate(name, 11, true).use { db ->
            db.query("SELECT protocol FROM network_servers").use { c ->
                assertEquals(1, c.count)
                c.moveToFirst()
                assertEquals("SMB", c.getString(0))
            }
            db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'link_peers'").use { assertEquals(0, it.count) }
            db.query("SELECT * FROM sync_jobs").use { assertEquals(0, it.count) }
        }
    }
}
