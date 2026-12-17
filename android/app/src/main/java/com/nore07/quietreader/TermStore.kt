package com.nore07.quietreader

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import java.util.UUID
import java.util.concurrent.Callable

@Dao
interface TermDao {
    @Query("SELECT * FROM terms WHERE bookId=:id ORDER BY name COLLATE NOCASE")
    fun list(id: String): List<Term>

    @Upsert fun put(term: Term)

    @Query("DELETE FROM terms WHERE bookId=:bookId AND id=:id")
    fun delete(bookId: String, id: String)

    @Query("DELETE FROM terms WHERE bookId=:id")
    fun clear(id: String)
}

private fun Library.requireText(id: String) {
    val book = requireNotNull(db.books().find(id)) { "书籍不存在" }
    require(book.format == "TXT" || book.format == "EPUB") { "此格式不支持词条" }
}

fun Library.saveTerm(value: Term, expected: Term? = null): Term = db.runInTransaction(Callable {
    requireText(value.bookId)
    val terms = db.terms().list(value.bookId)
    val prior = terms.find { it.id == value.id }
    require(prior == expected) { "词条已变动，请重新打开" }
    val updated = value.copy(name = cleanName(value.name), note = value.note.trim(),
        aliases = value.aliases.map(::cleanName), revision = (prior?.revision ?: 0) + 1)
    validateTerm(updated, terms)
    db.terms().put(updated)
    updated
})

fun Library.dropTerm(term: Term) = db.runInTransaction {
    require(term in db.terms().list(term.bookId)) { "词条已变动，请重新打开" }
    db.terms().delete(term.bookId, term.id)
}

fun Library.inherit(source: String, target: String, requested: List<Term>): InheritancePlan =
    db.runInTransaction(Callable {
        require(source != target) { "请选择另一本书" }
        requireText(source)
        requireText(target)
        val original = db.terms().list(source).associateBy { it.id }
        require(requested.isNotEmpty() && requested.all { original[it.id] == it }) { "原书的词条已变动，请重新选择" }
        val existing = db.terms().list(target)
        val plan = planInheritance(requested, existing)
        for (term in plan.accepted) {
            val copied = term.copy(bookId = target, id = UUID.randomUUID().toString(), revision = 1)
            validateTerm(copied, emptyList())
            db.terms().put(copied)
        }
        plan
    })
