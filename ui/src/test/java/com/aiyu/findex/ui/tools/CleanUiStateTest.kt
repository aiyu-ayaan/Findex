package com.aiyu.findex.ui.tools

import androidx.compose.ui.state.ToggleableState
import com.aiyu.findex.core.model.StorageItem
import com.aiyu.findex.core.scanner.ScanGroup
import org.junit.Assert.assertEquals
import org.junit.Test

class CleanUiStateTest {
    private val images = ScanGroup("images", listOf(StorageItem("/i/a", "a", size = 1), StorageItem("/i/b", "b", size = 2)))
    private val videos = ScanGroup("videos", listOf(StorageItem("/v/c", "c", size = 4)))
    private val state = CleanUiState(isScanning = false, groups = listOf(images, videos), selected = setOf("/i/a", "/i/b"))

    @Test fun deselectedFileIsNotCleaned() {
        val s = state.toggled(listOf("/i/a"))
        assertEquals(listOf("/i/b"), s.selectedPaths)
        assertEquals(2L, s.selectedBytes)
        assertEquals(ToggleableState.Indeterminate, s.checkOf(images))
        assertEquals(ToggleableState.Off, s.checkOf(videos))
    }

    @Test fun partlySelectedGroupTurnsFullyOnThenOff() {
        val paths = images.files.map { it.path }
        val on = state.toggled(listOf("/i/a")).toggled(paths)
        assertEquals(ToggleableState.On, on.checkOf(images))
        assertEquals(ToggleableState.Off, on.toggled(paths).checkOf(images))
    }
}
