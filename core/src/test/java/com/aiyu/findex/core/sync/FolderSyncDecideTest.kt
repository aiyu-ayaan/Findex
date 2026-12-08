package com.aiyu.findex.core.sync

import com.aiyu.findex.core.sync.FolderSync.Companion.decide
import com.aiyu.findex.core.sync.FolderSync.Indexed
import com.aiyu.findex.core.sync.FolderSync.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderSyncDecideTest {
    private val a = FileMeta(10, 1_000)
    private val aEdited = FileMeta(12, 5_000)
    private val r = FileMeta(10, 2_000)
    private val rEdited = FileMeta(14, 9_000)
    private val synced = Indexed(a, r)

    private fun rules(dir: SyncDirection = SyncDirection.TWO_WAY, conflict: ConflictPolicy = ConflictPolicy.NEWER, mirror: Boolean = false) =
        Rules(dir, conflict, mirror, skipHidden = true, excludes = "")

    @Test fun unchangedDoesNothing() = assertEquals(SyncAction.NONE, decide(a, r, synced, rules()))

    @Test fun newOnOneSideCopiesAcross() {
        assertEquals(SyncAction.UPLOAD, decide(a, null, null, rules()))
        assertEquals(SyncAction.DOWNLOAD, decide(null, r, null, rules()))
    }

    @Test fun firstRunSameSizeIsRecordedNotCopied() = assertEquals(SyncAction.RECORD, decide(a, r, null, rules()))

    @Test fun editOnOneSideFlowsToTheOther() {
        assertEquals(SyncAction.UPLOAD, decide(aEdited, r, synced, rules()))
        assertEquals(SyncAction.DOWNLOAD, decide(a, rEdited, synced, rules()))
    }

    @Test fun conflictPolicies() {
        assertEquals(SyncAction.DOWNLOAD, decide(aEdited, rEdited, synced, rules(conflict = ConflictPolicy.NEWER)))
        assertEquals(SyncAction.UPLOAD, decide(aEdited, rEdited, synced, rules(conflict = ConflictPolicy.PHONE)))
        assertEquals(SyncAction.DOWNLOAD, decide(aEdited, rEdited, synced, rules(conflict = ConflictPolicy.SERVER)))
        assertEquals(SyncAction.KEEP_BOTH, decide(aEdited, rEdited, synced, rules(conflict = ConflictPolicy.KEEP_BOTH)))
        assertEquals(SyncAction.SKIP_CONFLICT, decide(aEdited, rEdited, synced, rules(conflict = ConflictPolicy.SKIP)))
        // Both new with different sizes is a conflict too.
        assertEquals(SyncAction.KEEP_BOTH, decide(aEdited, r, null, rules(conflict = ConflictPolicy.KEEP_BOTH)))
    }

    @Test fun deletionsRestoreUnlessMirrored() {
        assertEquals(SyncAction.UPLOAD, decide(a, null, synced, rules()))
        assertEquals(SyncAction.DOWNLOAD, decide(null, r, synced, rules()))
        assertEquals(SyncAction.DELETE_LOCAL, decide(a, null, synced, rules(mirror = true)))
        assertEquals(SyncAction.DELETE_REMOTE, decide(null, r, synced, rules(mirror = true)))
    }

    @Test fun editBeatsDeleteOnTheOtherSide() {
        assertEquals(SyncAction.UPLOAD, decide(aEdited, null, synced, rules(mirror = true)))
        assertEquals(SyncAction.DOWNLOAD, decide(null, rEdited, synced, rules(mirror = true)))
    }

    @Test fun goneOnBothSidesIsForgotten() = assertEquals(SyncAction.FORGET, decide(null, null, synced, rules()))

    @Test fun uploadOnlyNeverDownloads() {
        val up = rules(SyncDirection.UPLOAD)
        assertEquals(SyncAction.NONE, decide(null, r, null, up))
        assertEquals(SyncAction.NONE, decide(a, rEdited, synced, up))
        assertEquals(SyncAction.UPLOAD, decide(aEdited, rEdited, synced, up))
        assertEquals(SyncAction.FORGET, decide(null, r, synced, up))
        assertEquals(SyncAction.DELETE_REMOTE, decide(null, r, synced, rules(SyncDirection.UPLOAD, mirror = true)))
        assertEquals(SyncAction.UPLOAD, decide(a, null, synced, up))
    }

    @Test fun downloadOnlyNeverUploads() {
        val down = rules(SyncDirection.DOWNLOAD)
        assertEquals(SyncAction.NONE, decide(a, null, null, down))
        assertEquals(SyncAction.NONE, decide(aEdited, r, synced, down))
        assertEquals(SyncAction.DOWNLOAD, decide(aEdited, rEdited, synced, down))
        assertEquals(SyncAction.NONE, decide(a, null, synced, down))
        assertEquals(SyncAction.DELETE_LOCAL, decide(a, null, synced, rules(SyncDirection.DOWNLOAD, mirror = true)))
    }

    @Test fun filters() {
        val f = Rules(SyncDirection.TWO_WAY, ConflictPolicy.NEWER, false, skipHidden = true, excludes = "*.tmp, cache/**, Thumbs.db")
        assertFalse(f.keeps(".nomedia", ".nomedia"))
        assertFalse(f.keeps("a/b.TMP", "b.TMP"))
        assertFalse(f.keeps("cache/x/y.jpg", "y.jpg"))
        assertFalse(f.keeps("Thumbs.db", "Thumbs.db"))
        assertFalse(f.keeps("a.jpg.findex-part", "a.jpg.findex-part"))
        assertTrue(f.keeps("a/photo.jpg", "photo.jpg"))
    }

    @Test fun conflictNameKeepsExtension() {
        val n = FolderSync.conflictName("a/photo.jpg", 0)
        assertTrue(n, n.startsWith("a/photo (server ") && n.endsWith(").jpg"))
        assertTrue(FolderSync.conflictName("README", 0).startsWith("README (server "))
    }
}
