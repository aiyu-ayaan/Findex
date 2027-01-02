package com.aiyu.findex.core.scanner

import com.aiyu.findex.core.model.StorageItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class SimilarPhotosTest {
    private fun picture(seed: Int) = Random(seed).let { r -> IntArray(PhotoPrint.WIDTH * PhotoPrint.HEIGHT) { r.nextInt(40, 216) } }
    private fun IntArray.brighter(by: Int) = IntArray(size) { this[it] + by }
    private fun print(gray: IntArray, ratio: Float = 1.5f, at: Long = 0) =
        PhotoPrint.of(IntArray(gray.size) { gray[it].let { g -> (g shl 16) or (g shl 8) or g } }, ratio, at)
    private fun item(name: String) = StorageItem(path = "/$name", name = name, size = 1, lastModified = 0)

    @Test fun groupsEditedCopiesAndLeavesOthersOut() {
        val a = picture(1)
        val noisy = Random(9).let { r -> IntArray(a.size) { a[it] + r.nextInt(-1, 2) } }
        val photos = listOf(
            item("a") to print(a)!!, item("other") to print(picture(2), at = 1)!!,
            item("brighter") to print(a.brighter(15), at = 100_000)!!, item("noisy") to print(noisy, at = 200_000)!!,
            item("cropped") to print(a, ratio = 1f, at = 300_000)!!
        )
        assertEquals(listOf(listOf("a", "brighter", "noisy")), groupSimilar(photos).map { g -> g.map { it.name } })
    }

    @Test fun burstShotsMayDifferMore() {
        val a = picture(1)
        val moved = a.copyOf().also { p -> picture(3).copyInto(p, endIndex = p.size / 4) }
        assertEquals(1, groupSimilar(listOf(item("a") to print(a)!!, item("b") to print(moved, at = 2_000)!!)).size)
        assertEquals(0, groupSimilar(listOf(item("a") to print(a)!!, item("b") to print(moved, at = 60_000)!!)).size)
    }

    @Test fun plainPicturesAreLeftOut() = assertNull(print(IntArray(PhotoPrint.WIDTH * PhotoPrint.HEIGHT) { 250 + it % 3 }))
}
