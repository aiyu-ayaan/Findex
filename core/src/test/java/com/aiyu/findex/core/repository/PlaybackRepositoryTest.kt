package com.aiyu.findex.core.repository

import com.aiyu.findex.core.repository.PlaybackRepository.Companion.isWorthResuming
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRepositoryTest {
    @Test
    fun resumesOnlyInTheMiddle() {
        assertFalse(isWorthResuming(4_999, 60_000))
        assertTrue(isWorthResuming(5_000, 60_000))
        assertFalse(isWorthResuming(55_000, 60_000))
        assertTrue(isWorthResuming(55_000, 0)) // unknown duration
    }
}
