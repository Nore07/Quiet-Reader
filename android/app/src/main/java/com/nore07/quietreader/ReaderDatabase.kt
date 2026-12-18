package com.nore07.quietreader

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "books")
data class Book(
    @PrimaryKey val id: String,
    val title: String,
    val format: String,
    val author: String = "",
    val encoding: String = "",
    val category: String = "",
    val added: Long = System.currentTimeMillis(),
    val opened: Long = 0,
    val chapter: Int = 0,
    val offset: Int = 0,
    val quote: String = "",
    val chapterTitle: String = "",
    val progress: Float = 0f,
    val removed: Boolean = false,
    @ColumnInfo(defaultValue = "''") val resource: String = "",
    @ColumnInfo(defaultValue = "''") val cover: String = ""
) {
    fun positionIn(doc: Document) = doc.locate(chapter, offset, resource, quote)
}

@Dao
interface BookDao {
    @Query("SELECT * FROM books WHERE removed=0 ORDER BY opened DESC, added DESC, title")
    fun shelf(): Flow<List<Book>>

    @Query("SELECT id FROM books WHERE removed=0")
    fun activeIds(): List<String>

    @Query("SELECT * FROM books WHERE id=:id")
    fun find(id: String): Book?

    @Query("SELECT * FROM books ORDER BY added")
    fun records(): List<Book>

    @Upsert fun put(book: Book)

    @Query("UPDATE books SET chapter=:chapter, [offset]=:offset, quote=:quote, resource=:resource, chapterTitle=:title, progress=:progress, opened=:time WHERE id=:id")
    fun savePosition(id: String, chapter: Int, offset: Int, quote: String, resource: String, title: String, progress: Float, time: Long)
}

@Database(entities = [Book::class, Bookmark::class, SavedJump::class, Term::class, StyleRow::class],
    version = 5, exportSchema = true, autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5)
    ])
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun books(): BookDao
    abstract fun notes(): NoteDao
    abstract fun terms(): TermDao
    abstract fun styles(): StyleDao

    companion object {
        fun open(context: Context): ReaderDatabase =
            Room.databaseBuilder(context.applicationContext, ReaderDatabase::class.java, "quietreader.db").build()
    }
}
