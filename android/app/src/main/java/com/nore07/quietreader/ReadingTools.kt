package com.nore07.quietreader

enum class ShelfOrder(val label: String) { Recent("最近阅读"), Added("最近导入"), Title("按书名") }

internal data class ShelfRow(val category: String, val books: List<Book>, val sectionSize: Int)

// Keep both sections and volumes in the order of the user's current sort.
internal fun shelfRows(sortedBooks: List<Book>, columns: Int): List<ShelfRow> =
    sortedBooks.groupBy { it.category }.flatMap { (category, section) ->
        section.chunked(columns).mapIndexed { index, books ->
            ShelfRow(category, books, if (index == 0) section.size else 0)
        }
    }

fun filterShelf(books: List<Book>, query: String, category: String?, order: ShelfOrder): List<Book> {
    val keyword = query.trim()
    val filtered = books.filter {
        !it.removed && (category == null || category == it.category) &&
            (keyword.isBlank() || it.title.contains(keyword, true) || it.author.contains(keyword, true))
    }
    return when (order) {
        ShelfOrder.Recent -> filtered.sortedWith(compareByDescending<Book> { it.opened }.thenByDescending { it.added })
        ShelfOrder.Added -> filtered.sortedByDescending { it.added }
        ShelfOrder.Title -> filtered.sortedBy { it.title }
    }
}

data class JumpHistory(val back: List<Position> = emptyList(), val forward: List<Position> = emptyList()) {
    private fun List<Position>.append(p: Position) = if (p == lastOrNull()) this else (this + p).takeLast(30)

    fun push(current: Position) = JumpHistory(back.append(current))

    fun move(current: Position, ahead: Boolean): Pair<JumpHistory, Position>? {
        val from = if (ahead) forward else back
        val target = from.lastOrNull() ?: return null
        val changed = if (ahead) JumpHistory(back.append(current), forward.dropLast(1))
            else JumpHistory(back.dropLast(1), forward.append(current))
        return changed to target
    }
}

data class SearchQuery(val word: String, val aliases: List<String> = emptyList())
data class SearchHit(val position: Position, val length: Int, val excerpt: String)
data class SearchResults(val items: List<SearchHit> = emptyList(), val truncated: Boolean = false)
data class SearchSession(
    val query: SearchQuery = SearchQuery(""),
    val results: SearchResults = SearchResults(),
    val selected: Int = -1,
    val running: Boolean = false
) {
    val hit: SearchHit? get() = results.items.getOrNull(selected)
}

fun Document.findAll(query: SearchQuery, limit: Int = 2000, check: () -> Unit = {}): SearchResults {
    val terms = (listOf(query.word) + query.aliases).map(String::trim).filter(String::isNotEmpty)
        .distinctBy { it.lowercase() }.sortedByDescending { it.length }.groupBy { it.first().lowercaseChar() }
    if (terms.isEmpty()) return SearchResults()
    val output = mutableListOf<SearchHit>()
    for ((chapter, section) in chapters.withIndex()) {
        val text = section.text
        var offset = 0
        var checkpoint = 0
        while (offset < text.length) {
            if (offset >= checkpoint) {
                check()
                checkpoint = offset + 4096
            }
            val word = terms[text[offset].lowercaseChar()]?.firstOrNull { text.startsWith(it, offset, ignoreCase = true) }
            if (word == null) {
                offset++
                continue
            }
            if (output.size >= limit) return SearchResults(output, truncated = true)
            var left = maxOf(0, offset - 22)
            var right = minOf(text.length, offset + word.length + 28)
            if (left > 0 && text[left].isLowSurrogate()) left--
            if (right < text.length && text[right].isLowSurrogate()) right++
            val excerpt = text.substring(left, right).replace('\n', ' ').replace('\uFFFC', ' ').trim()
            output += SearchHit(Position(chapter, offset), word.length, excerpt)
            offset += word.length
        }
    }
    return SearchResults(output)
}
