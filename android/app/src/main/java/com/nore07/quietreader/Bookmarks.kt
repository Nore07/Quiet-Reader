package com.nore07.quietreader

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName = "bookmarks", indices = [Index("bookId")])
data class Bookmark(
    val bookId: String,
    val chapter: Int,
    val offset: Int,
    val resource: String,
    val title: String,
    val excerpt: String,
    val note: String = "",
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val created: Long = System.currentTimeMillis()
) {
    fun positionIn(doc: Document) = doc.locate(chapter, offset, resource, excerpt)

    companion object {
        const val LIMIT = 200
        const val NOTE_LIMIT = 1000
        fun at(loaded: Loaded, position: Position): Bookmark {
            val doc = loaded.doc
            val p = doc.clamp(position)
            val chapter = doc.chapters[p.chapter]
            return Bookmark(loaded.book.id, p.chapter, p.offset, chapter.resource, chapter.title,
                if (loaded.book.format == "PDF") "" else doc.quoteAt(p, 100))
        }
    }
}

@Entity(tableName = "jumps", primaryKeys = ["bookId", "slot", "ahead"])
data class SavedJump(val bookId: String, val slot: Int, val ahead: Boolean, val chapter: Int, val offset: Int)

@Dao
interface NoteDao {
    @Query("SELECT * FROM bookmarks WHERE bookId=:id ORDER BY chapter, [offset], created")
    fun observe(id: String): Flow<List<Bookmark>>

    @Query("SELECT * FROM bookmarks WHERE bookId=:id ORDER BY chapter, [offset], created")
    fun list(id: String): List<Bookmark>

    @Upsert fun put(bookmark: Bookmark)

    @Query("DELETE FROM bookmarks WHERE id=:id AND bookId=:book")
    fun delete(book: String, id: String)

    @Query("DELETE FROM bookmarks WHERE bookId=:id")
    fun clear(id: String)

    @Query("SELECT * FROM jumps WHERE bookId=:id ORDER BY slot")
    fun jumps(id: String): List<SavedJump>

    @Insert fun addJumps(list: List<SavedJump>)

    @Query("DELETE FROM jumps WHERE bookId=:book")
    fun clearJumps(book: String)
}

fun Library.putBookmark(bookmark: Bookmark) = db.runInTransaction {
    requireNotNull(db.books().find(bookmark.bookId)) { "书籍不存在" }
    val list = db.notes().list(bookmark.bookId)
    require(list.size < Bookmark.LIMIT || list.any { it.id == bookmark.id }) { "每本书最多保存 200 条书签" }
    require(bookmark.note.length <= Bookmark.NOTE_LIMIT) { "笔记最多 1000 字" }
    db.notes().put(bookmark.copy(note = bookmark.note.trim()))
}

fun Library.history(id: String): JumpHistory {
    val records = db.notes().jumps(id)
    fun direction(ahead: Boolean) = records.filter { it.ahead == ahead }.map { Position(it.chapter, it.offset) }
    return JumpHistory(direction(false), direction(true))
}

fun Library.saveHistory(id: String, history: JumpHistory) = db.runInTransaction {
    db.notes().clearJumps(id)
    fun batch(list: List<Position>, ahead: Boolean) = list.mapIndexed { i, p ->
        SavedJump(id, i, ahead, p.chapter, p.offset)
    }
    db.notes().addJumps(batch(history.back, false) + batch(history.forward, true))
}

fun Library.editBook(id: String, title: String, category: String, remove: Boolean) {
    val book = requireNotNull(db.books().find(id)) { "未找到书籍" }
    require(title.isNotBlank() && title.trim().length <= 200) { "书名应为 1 到 200 字" }
    require(category.trim().length <= 32) { "分类最多 32 字" }
    db.books().put(book.copy(title = title.trim(), category = category.trim(), removed = remove))
}
