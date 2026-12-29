package com.aiyu.findex.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedbackDetailsTest {
    @Test fun detailsFollowTheText() = assertEquals("It stops\n\n[Android 15]", withDetails(" It stops ", "Android 15"))

    @Test fun ratingWithoutTextSendsDetailsOnly() = assertEquals("[Android 15]", withDetails(null, "Android 15"))

    @Test fun longTextWinsOverDetails() = "x".repeat(4_995).let { assertEquals(it, withDetails(it, "Android 15")) }
}
