package com.aiyu.findex.core.scanner

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import com.aiyu.findex.core.model.StorageItem
import java.io.File
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

/**
 * What a photo looks like in 256 bits: for each of 16 x 16 points, whether the picture gets darker to the right.
 * Resizing, compression and small edits change few bits. [color] is the average colour, [ratio] width by height.
 */
internal class PhotoPrint(val bits: LongArray, val color: IntArray, val ratio: Float, val takenAt: Long) {

    fun isLike(other: PhotoPrint): Boolean {
        if (abs(ratio - other.ratio) > ratio * MAX_RATIO_CHANGE) return false
        if (color.indices.any { abs(color[it] - other.color[it]) > MAX_COLOR_CHANGE }) return false
        val limit = if (abs(takenAt - other.takenAt) <= BURST_MS) BURST_BITS else SAME_BITS
        return bits.indices.sumOf { (bits[it] xor other.bits[it]).countOneBits() } <= limit
    }

    companion object {
        const val WIDTH = 17
        const val HEIGHT = 16
        private const val SAME_BITS = 20
        /** Shots of one burst differ more: people and the camera move. */
        private const val BURST_BITS = 64
        private const val BURST_MS = 10_000L
        private const val MAX_RATIO_CHANGE = 0.05f
        private const val MAX_COLOR_CHANGE = 24
        /** Less contrast than this is a plain area, where noise alone decides the bits. */
        private const val MIN_CONTRAST = 24

        /** [pixels] is the photo scaled to [WIDTH] x [HEIGHT]; null for a plain picture, which can't be compared. */
        fun of(pixels: IntArray, ratio: Float, takenAt: Long): PhotoPrint? {
            fun channel(shift: Int) = pixels.sumOf { it shr shift and 0xFF } / pixels.size
            val gray = IntArray(pixels.size) { i ->
                val p = pixels[i]
                ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            }
            if (gray.max() - gray.min() < MIN_CONTRAST) return null
            val bits = LongArray(4)
            var n = 0
            for (y in 0 until HEIGHT) for (x in 0 until WIDTH - 1) {
                // A small step counts as none, so noise in the sky doesn't flip bits.
                if (gray[y * WIDTH + x] > gray[y * WIDTH + x + 1] + 2) bits[n / 64] = bits[n / 64] or (1L shl n % 64)
                n++
            }
            return PhotoPrint(bits, intArrayOf(channel(16), channel(8), channel(0)), ratio, takenAt)
        }

        fun of(file: File): PhotoPrint? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 64) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val photo = BitmapFactory.decodeFile(file.path, options) ?: return null
            val small = Bitmap.createScaledBitmap(photo, WIDTH, HEIGHT, true)
            val pixels = IntArray(WIDTH * HEIGHT)
            small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
            if (small !== photo) small.recycle()
            photo.recycle()
            return of(pixels, bounds.outWidth.toFloat() / bounds.outHeight, takenAt(file))
        }

        private fun takenAt(file: File): Long {
            val date = runCatching { ExifInterface(file.path).getAttribute(ExifInterface.TAG_DATETIME) }.getOrNull()
            return try {
                date?.let { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT).parse(it)?.time }
            } catch (_: ParseException) {
                null
            } ?: file.lastModified()
        }
    }
}

/**
 * Groups of two or more photos that look alike. Each photo is compared with the first one of a group, not with its
 * neighbour: a slow pan would otherwise end up as one large group.
 */
internal fun groupSimilar(photos: List<Pair<StorageItem, PhotoPrint>>): List<List<StorageItem>> {
    val groups = mutableListOf<Pair<PhotoPrint, MutableList<StorageItem>>>()
    photos.sortedBy { it.second.takenAt }.forEach { (item, print) ->
        val group = groups.firstOrNull { it.first.isLike(print) }
        if (group != null) group.second += item else groups += print to mutableListOf(item)
    }
    return groups.map { it.second }.filter { it.size > 1 }
}
