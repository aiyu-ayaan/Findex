package com.aiyu.findex.core.model

/** Names the way people count: "2 b" before "10 a", ignoring case. */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i] in '0'..'9' && b[j] in '0'..'9') {
                val endA = a.numberEnd(i)
                val endB = b.numberEnd(j)
                // Digits are compared as text, so a long number can't overflow: without zeros the longer one is larger.
                val x = a.substring(i, endA).trimStart('0')
                val y = b.substring(j, endB).trimStart('0')
                val order = if (x.length != y.length) x.length.compareTo(y.length) else x.compareTo(y)
                if (order != 0) return order
                i = endA
                j = endB
            } else {
                val order = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (order != 0) return order
                i++
                j++
            }
        }
        val rest = (a.length - i).compareTo(b.length - j)
        // "01" and "1" count the same; a fixed order keeps the list stable.
        return if (rest != 0) rest else a.compareTo(b)
    }

    private fun String.numberEnd(from: Int): Int {
        var end = from
        while (end < length && this[end] in '0'..'9') end++
        return end
    }
}
