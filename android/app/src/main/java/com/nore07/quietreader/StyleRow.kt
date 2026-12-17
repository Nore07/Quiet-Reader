package com.nore07.quietreader

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert

/** The database is authoritative. The preference file is a fast startup cache for the theme. */
@Entity(tableName = "reading_style")
data class StyleRow(
    val paper: String,
    val size: Int,
    val font: String,
    val leading: Int,
    val spacing: Int,
    val paragraph: Int,
    val margin: Int,
    @PrimaryKey val id: Int = 1
) {
    fun appearance() = Appearance(Paper.valueOf(paper), size, BookFont.valueOf(font), leading, spacing, paragraph, margin)
}

fun Appearance.row() = StyleRow(paper.name, size, font.name, leading, spacing, paragraph, margin)

@Dao
interface StyleDao {
    @Query("SELECT * FROM reading_style WHERE id = 1")
    fun get(): StyleRow?
    @Upsert fun put(style: StyleRow)
}
