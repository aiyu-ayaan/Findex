package com.aiyu.findex.core.analytics

import com.aiyu.findex.core.model.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingPromptTest {
    private val day = 24 * 60 * 60 * 1000L
    private val used = AppSettings(ratingSince = 0, opens = 5)

    @Test fun firstAskAfterFiveOpensAndThreeDays() {
        assertTrue(used.shouldAskRating(3 * day))
        assertFalse(used.shouldAskRating(3 * day - 1))
        assertFalse(used.copy(opens = 4).shouldAskRating(3 * day))
    }

    @Test fun laterAsksWaitLongerAndStop() {
        val asked = used.copy(ratingAsks = 1, opens = 10)
        assertTrue(asked.shouldAskRating(90 * day))
        assertFalse(asked.shouldAskRating(89 * day))
        assertFalse(asked.copy(opens = 9).shouldAskRating(90 * day))
        assertFalse(asked.copy(ratingAsks = 3).shouldAskRating(900 * day))
        assertFalse(used.copy(rated = true).shouldAskRating(900 * day))
    }
}
