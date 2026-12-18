package com.nore07.quietreader

internal data class FlowBlock(val chapter: Int, val start: Int, val end: Int)

/** Keep native text views short, with at most one decoded illustration in each. */
internal fun flowBlocks(doc: Document): List<FlowBlock> = buildList {
    doc.chapters.forEachIndexed { index, chapter ->
        val edges = chunkBounds(chapter.text, 1200)
        var picture = 0
        for (i in 0 until edges.lastIndex) {
            var start = edges[i]
            val end = edges[i + 1]
            var seenImage = false
            while (picture < chapter.images.size && chapter.images[picture].offset < end) {
                val offset = chapter.images[picture++].offset
                if (seenImage && offset > start) {
                    add(FlowBlock(index, start, offset))
                    start = offset
                }
                seenImage = true
            }
            add(FlowBlock(index, start, end))
        }
    }
}

internal fun List<FlowBlock>.indexFor(position: Position): Int {
    val match = binarySearch { block ->
        when {
            block.chapter != position.chapter -> block.chapter.compareTo(position.chapter)
            block.end <= position.offset -> -1
            block.start > position.offset -> 1
            else -> 0
        }
    }
    return if (match >= 0) match else (-match - 1).coerceIn(indices)
}
