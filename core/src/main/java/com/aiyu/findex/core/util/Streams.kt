package com.aiyu.findex.core.util

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** At most [limit] bytes. InputStream.readNBytes does the same, but only from Android 13. */
internal fun InputStream.readUpTo(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}
