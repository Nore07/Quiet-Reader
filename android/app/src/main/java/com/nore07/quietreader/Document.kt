package com.nore07.quietreader

/** Text positions are UTF-16 indices into normalized chapter text, never a layout page number. */
data class Position(val chapter: Int = 0, val offset: Int = 0)
data class Destination(val resource: String, val fragment: String = "")
data class BookLink(val start: Int, val end: Int, val target: Destination)
data class Illustration(val offset: Int, val path: String, val description: String)
data class Heading(val start: Int, val end: Int, val level: Int)
data class ContentsEntry(val title: String, val depth: Int, val position: Position)
data class Chapter(
    val title: String,
    val text: String,
    val resource: String = "",
    val anchors: Map<String, Int> = emptyMap(),
    val links: List<BookLink> = emptyList(),
    val images: List<Illustration> = emptyList(),
    val headings: List<Heading> = emptyList()
)

data class Document(
    val chapters: List<Chapter>,
    val title: String = "",
    val author: String = "",
    val encoding: String = "",
    val cover: String = "",
    val toc: List<ContentsEntry> = emptyList(),
    val mixedLayout: Boolean = false,
    val pdf: Boolean = false
) {
    init { require(chapters.isNotEmpty()) { "书中没有可阅读的章节" } }
    val contents by lazy {
        toc.ifEmpty { chapters.mapIndexed { index, chapter -> ContentsEntry(chapter.title, 0, Position(index)) } }
    }
    private val starts = chapters.runningFold(0) { sum, chapter -> sum + chapter.text.length }
    private val byResource by lazy {
        chapters.indices.filter { chapters[it].resource.isNotBlank() }.associateBy { chapters[it].resource }
    }

    fun follow(target: Destination): Position? {
        val chapter = byResource[target.resource] ?: return null
        val offset = if (target.fragment.isBlank()) 0 else chapters[chapter].anchors[target.fragment] ?: return null
        return clamp(Position(chapter, offset))
    }

    fun locate(chapter: Int, offset: Int, resource: String, quote: String): Position {
        val fallback = clamp(Position(byResource[resource] ?: chapter, offset))
        return clamp(fallback.copy(offset = relocate(chapters[fallback.chapter].text, fallback.offset, quote)))
    }

    fun quoteAt(position: Position, length: Int = 48): String {
        val p = clamp(position)
        val text = chapters[p.chapter].text
        val end = minOf(p.offset + length, text.length).let {
            if (it < text.length && text[it].isLowSurrogate()) it - 1 else it
        }
        return text.substring(p.offset, end)
    }

    fun progressInChapter(position: Position): Float {
        val p = clamp(position)
        return p.offset.toFloat() / chapters[p.chapter].text.lastIndex.coerceAtLeast(1)
    }

    fun withinChapter(chapter: Int, fraction: Float): Position {
        val n = chapters[chapter].text.lastIndex
        return clamp(Position(chapter, (n * fraction.coerceIn(0f, 1f)).toInt()))
    }

    fun clamp(position: Position): Position {
        val index = position.chapter.coerceIn(chapters.indices)
        val text = chapters[index].text
        val n = position.offset.coerceIn(0, text.lastIndex.coerceAtLeast(0))
        return Position(index, if (n > 0 && text[n].isLowSurrogate()) n - 1 else n)
    }

    fun totalProgress(position: Position, lastPage: Boolean = false): Float {
        val p = clamp(position)
        if (pdf) return (p.chapter + 1f) / chapters.size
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
