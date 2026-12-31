package com.aiyu.findex.ui.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LargeFilesThresholdsTest {

    @Test fun largeFileSizeThresholdsMatchDecimalShortFileSize() {
        assertEquals(
            listOf(10_000_000L, 50_000_000L, 100_000_000L, 500_000_000L, 1_000_000_000L),
            LARGE_FILE_SIZES
        )
        val defaultState = LargeFilesUiState()
        assertEquals(100_000_000L, defaultState.minBytes)
        assertTrue(defaultState.minBytes in LARGE_FILE_SIZES)
    }
}
