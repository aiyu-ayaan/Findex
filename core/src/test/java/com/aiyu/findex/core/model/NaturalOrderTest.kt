package com.aiyu.findex.core.model

import com.aiyu.findex.core.operation.TransferGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NaturalOrderTest {
    @Test fun numbersCountInsteadOfSpelling() {
        val names = listOf("20_x.mp4", "1_x.mp4", "B10", "b9", "13_x.mp4", "2_x.mp4", "a", "a 99999999999999999999999", "a 100")
        assertEquals(
            listOf("1_x.mp4", "2_x.mp4", "13_x.mp4", "20_x.mp4", "a", "a 100", "a 99999999999999999999999", "b9", "B10"),
            names.sortedWith(NaturalOrder)
        )
    }

    @Test fun zerosDoNotChangeTheNumber() {
        assertEquals(listOf("f 1", "f 02", "f 3", "f 010"), listOf("f 010", "f 3", "f 02", "f 1").sortedWith(NaturalOrder))
        assertTrue(NaturalOrder.compare("01", "1") != 0)
    }

    @Test fun dropIsRefusedIntoItselfAndWhereItIs() {
        assertTrue(TransferGate.canDrop(listOf("/a/x"), "/b"))
        assertFalse(TransferGate.canDrop(listOf("/a/x"), "/a"))
        assertFalse(TransferGate.canDrop(listOf("/a/x"), "/a/x/y"))
        assertFalse(TransferGate.canDrop(listOf("/a/x"), "/a/x"))
        assertTrue(TransferGate.canDrop(listOf("/a/x"), "/a/xy"))
    }
}
