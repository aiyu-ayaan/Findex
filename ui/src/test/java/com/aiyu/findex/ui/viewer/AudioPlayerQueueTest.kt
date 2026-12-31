package com.aiyu.findex.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPlayerQueueTest {
    @Test fun smallFolderReturnsAllTracksUnchanged() {
        val tracks = (0 until 50).map { "/music/track_%04d.mp3".format(it) }
        val result = windowQueue(tracks, tracks[25])
        assertEquals(tracks, result)
    }

    @Test fun largeFolderWindowsCenteredAroundOpenedTrack() {
        val tracks = (0 until 5_000).map { "/voice/note_%05d.opus".format(it) }

        // Middle of folder
        val midTarget = tracks[2_500]
        val mid = windowQueue(tracks, midTarget)
        assertEquals(MAX_AUDIO_QUEUE_ITEMS, mid.size)
        assertTrue(midTarget in mid)
        assertEquals(tracks[2_400], mid.first())
        assertEquals(tracks[2_599], mid.last())

        // Start of folder
        val startTarget = tracks[3]
        val start = windowQueue(tracks, startTarget)
        assertEquals(MAX_AUDIO_QUEUE_ITEMS, start.size)
        assertTrue(startTarget in start)
        assertEquals(tracks.first(), start.first())

        // Near end of folder
        val nearEndTarget = tracks[4_980]
        val nearEnd = windowQueue(tracks, nearEndTarget)
        assertEquals(MAX_AUDIO_QUEUE_ITEMS, nearEnd.size)
        assertTrue(nearEndTarget in nearEnd)
        assertEquals(tracks.last(), nearEnd.last())
        assertEquals(tracks[4_800], nearEnd.first())

        // Exact last item
        val lastTarget = tracks.last()
        val last = windowQueue(tracks, lastTarget)
        assertEquals(MAX_AUDIO_QUEUE_ITEMS, last.size)
        assertEquals(lastTarget, last.last())
    }

    @Test fun nullOrUnknownTargetTakesFirstWindow() {
        val tracks = (0 until 500).map { "/music/%03d.mp3".format(it) }
        assertEquals(tracks.take(MAX_AUDIO_QUEUE_ITEMS), windowQueue(tracks, null))
        assertEquals(tracks.take(MAX_AUDIO_QUEUE_ITEMS), windowQueue(tracks, "/music/missing.mp3"))
    }
}
