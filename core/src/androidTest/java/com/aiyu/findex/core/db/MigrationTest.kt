package com.aiyu.findex.core.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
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

    @Test fun v11ToV12DropsOpenTabs() {
        helper.createDatabase(name, 11).close()
        helper.runMigrationsAndValidate(name, 12, true).use { db ->
            db.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'open_tabs'").use { assertEquals(0, it.count) }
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
