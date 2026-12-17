package com.nore07.quietreader

/** Text positions are UTF-16 indices into normalized chapter text, never a layout page number. */
data class Position(val chapter: Int = 0, val offset: Int = 0)
data class Chapter(val title: String, val text: String)

data class Document(
    val chapters: List<Chapter>,
    val title: String = "",
    val author: String = "",
    val encoding: String = ""
) {
    init { require(chapters.isNotEmpty()) { "书中没有可阅读的章节" } }
    private val starts = chapters.runningFold(0) { sum, chapter -> sum + chapter.text.length }

    fun clamp(position: Position): Position {
        val index = position.chapter.coerceIn(chapters.indices)
        val text = chapters[index].text
        val n = position.offset.coerceIn(0, text.lastIndex.coerceAtLeast(0))
        return Position(index, if (n > 0 && text[n].isLowSurrogate()) n - 1 else n)
    }

    fun totalProgress(position: Position, lastPage: Boolean = false): Float {
        val p = clamp(position)
        if (lastPage && p.chapter == chapters.lastIndex) return 1f
        return (starts[p.chapter] + p.offset).toFloat() / starts.last().coerceAtLeast(1)
    }
}

fun relocate(text: String, offset: Int, quote: String): Int {
    val n = offset.coerceIn(0, text.lastIndex.coerceAtLeast(0))
    if (quote.isBlank() || text.startsWith(quote, n)) return n
    val right = text.indexOf(quote, n)
    val left = text.lastIndexOf(quote, n)
    return when {
        left < 0 -> if (right >= 0) right else n
        right < 0 || n - left <= right - n -> left
        else -> right
    }
}

/** Edges include the exclusive end. Binary search picks the next page at an exact break. */
fun segmentAt(edges: IntArray, offset: Int): Int {
    val result = edges.binarySearch(offset)
    return (if (result < 0) -result - 2 else result).coerceIn(0, (edges.size - 2).coerceAtLeast(0))
}

fun chunkBounds(text: String, size: Int = 12000): IntArray {
    require(size >= 2)
    val bounds = mutableListOf(0)
    while (bounds.last() < text.length) {
        val begin = bounds.last()
        var end = minOf(text.length, begin + size)
        if (end < text.length) {
            for (i in end - 1 downTo begin + size / 2) {
                if (text[i] == '\n') { end = i + 1; break }
            }
            if (text[end - 1].isHighSurrogate()) end--
        }
        bounds += end
    }
    return bounds.toIntArray()
}

/** An oversized line occupies its own page. All ranges are contiguous and half open. */
fun pageBreaks(lineStarts: IntArray, lineTops: IntArray, viewport: Int): IntArray {
    require(lineStarts.size == lineTops.size && lineStarts.size >= 2 && viewport > 0)
    val pages = mutableListOf(0)
    var first = 0
    for (line in 0 until lineStarts.lastIndex) {
        if (line > first && lineTops[line + 1] - lineTops[first] > viewport && lineStarts[line] < lineStarts.last()) {
            pages += lineStarts[line]
            first = line
        }
    }
    pages += lineStarts.last()
    return pages.toIntArray()
}
