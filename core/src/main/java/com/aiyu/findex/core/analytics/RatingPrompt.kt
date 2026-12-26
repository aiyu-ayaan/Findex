package com.aiyu.findex.core.analytics

import com.aiyu.findex.core.model.AppSettings

private const val MAX_ASKS = 3
private const val DAY_MS = 24 * 60 * 60 * 1000L

/**
 * Whether to ask for a rating now. First after 3 days and 5 launches; if closed without a rating, again after
 * 90 days and 10 launches, 3 times at most. Never after a rating was sent.
 */
fun AppSettings.shouldAskRating(now: Long): Boolean {
    if (rated || ratingAsks >= MAX_ASKS) return false
    val first = ratingAsks == 0
    return opens >= (if (first) 5 else 10) && now - ratingSince >= (if (first) 3 else 90) * DAY_MS
}
