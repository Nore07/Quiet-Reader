package com.nore07.quietreader

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import java.util.UUID

class NameList {
    @TypeConverter fun encode(names: List<String>) = names.joinToString("\n")
    @TypeConverter fun decode(raw: String): List<String> = raw.lines().filter(String::isNotBlank)
}

@Entity(tableName = "terms", indices = [Index("bookId")])
@TypeConverters(NameList::class)
data class Term(
    val bookId: String,
    val name: String,
    val note: String = "",
    val aliases: List<String> = emptyList(),
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val revision: Long = 0
) {
    fun names() = listOf(name) + aliases
    fun query() = SearchQuery(name, aliases)
    companion object {
        const val LIMIT = 500
        const val MAX_NAME = 60
        const val MAX_ALIASES = 60
        const val MAX_NOTE = 1000
    }
}

private val spaces = Regex("""[\s　]+""")
fun cleanName(raw: String): String = raw.replace("\u0000", "").trim().replace(spaces, " ")
fun parseAliases(raw: String) = raw.split(';', '；', '\r', '\n').map(::cleanName).filter(String::isNotEmpty)

fun validateTerm(term: Term, terms: List<Term>) {
    require(term.note.length <= Term.MAX_NOTE) { "词条说明最多 1000 字" }
    require(term.aliases.size <= Term.MAX_ALIASES) { "每个词条最多添加 60 个别名" }
    val names = term.names()
    require(names.all { it.isNotBlank() && it.length <= Term.MAX_NAME && it == cleanName(it) &&
        '\uFFFC' !in it && ';' !in it && '；' !in it }) { "称呼应为 1 至 60 个字，不能包含分号或插图" }
    val folded = names.map { it.lowercase() }.toSet()
    require(names.size == folded.size) { "主名和别名不能重复" }
    val others = terms.filterNot { it.id == term.id }
    require(others.size < Term.LIMIT) { "每本书最多 500 条词条" }
    require(others.none { other -> other.names().any { it.lowercase() in folded } }) { "主名或别名已被其他词条使用" }
}

fun filterTerms(terms: List<Term>, keyword: String): List<Term> {
    val key = keyword.trim()
    if (key.isEmpty()) return terms
    return terms.mapNotNull { term ->
        val weight = when {
            term.names().any { it.equals(key, true) } -> 0
            term.names().any { it.contains(key, true) } -> 1
            term.note.contains(key, true) -> 2
            else -> return@mapNotNull null
        }
        term to weight
    }.sortedBy { it.second }.map { it.first }
}

data class TermMark(val start: Int, val end: Int, val name: String, val term: Term)

class TermIndex(terms: List<Term>) {
    private val groups = terms.flatMap { term -> term.names().map { name -> name to term } }
        .filter { it.first.isNotBlank() }.sortedByDescending { it.first.length }
        .groupBy { it.first.first().lowercaseChar() }

    /** Scan forward once; a longer literal at this position consumes its shorter prefix. */
    fun matches(text: String, from: Int = 0, until: Int = text.length): List<TermMark> {
        if (groups.isEmpty()) return emptyList()
        val result = mutableListOf<TermMark>()
        var offset = (from - Term.MAX_NAME).coerceAtLeast(0)
        while (offset < minOf(until, text.length)) {
            val match = groups[text[offset].lowercaseChar()]?.firstOrNull {
                text.startsWith(it.first, offset, ignoreCase = true)
            }
            if (match == null) {
                offset++
            } else {
                val end = offset + match.first.length
                if (end > from) result += TermMark(offset, end, match.first, match.second)
                offset = end
            }
        }
        return result
    }
}

data class AliasUndo(val visit: Long, val ticket: Long, val before: Term, val after: Term) {
    fun allowed(currentVisit: Long, currentTicket: Long, current: Term?) =
        visit == currentVisit && ticket == currentTicket && current == after
}

data class InheritancePlan(val accepted: List<Term>, val skipped: List<Term>)
fun planInheritance(selected: List<Term>, existing: List<Term>): InheritancePlan {
    val known = existing.flatMap { it.names() }.map { it.lowercase() }.toMutableSet()
    val accepted = mutableListOf<Term>()
    val skipped = mutableListOf<Term>()
    for (term in selected) {
        val names = term.names().map { it.lowercase() }
        if (existing.size + accepted.size >= Term.LIMIT || names.any { it in known }) {
            skipped += term
        } else {
            accepted += term
            known += names
        }
    }
    return InheritancePlan(accepted, skipped)
}
