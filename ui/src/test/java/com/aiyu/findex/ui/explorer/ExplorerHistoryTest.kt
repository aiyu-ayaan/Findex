package com.aiyu.findex.ui.explorer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExplorerHistoryTest {
    private val root = "/storage/emulated/0"
    private val start = ExplorerLocation(root = root, rootName = "Internal", path = root)

    private fun ExplorerLocation.go(path: String) = visit(root, rootName, path)

    @Test
    fun backReturnsToPreviousFoldersInOrder() {
        val t = start.go("$root/Download").go(root)
        val back1 = t.stepBack()!!
        assertEquals("$root/Download", back1.path)
        assertEquals(root, back1.stepBack()!!.path)
        assertNull(back1.stepBack()!!.stepBack())
    }

    @Test
    fun visitingTheSameFolderAddsNothing() {
        assertEquals(start, start.go(root))
    }

    @Test
    fun backSkipsEntriesEqualToTheCurrentFolder() {
        // A → A/B recorded, then "up" back to A without recording: history ends with A itself.
        val t = start.go("$root/A").copy(path = root)
        assertNull(t.stepBack())
    }

    @Test
    fun backRestoresTheVolumeOfTheEntry() {
        val sd = start.visit("/storage/1234-5678", "SD card", "/storage/1234-5678/Music")
        val back = sd.stepBack()!!
        assertEquals(root, back.root)
        assertEquals("Internal", back.rootName)
    }

    @Test
    fun historyIsCapped() {
        var t = start
        repeat(80) { t = t.go("$root/f$it") }
        assertEquals(50, t.history.size)
    }
}
