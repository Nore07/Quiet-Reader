package com.nore07.quietreader

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.CopyOnWriteArrayList

/** Only the isolated QA process can see these synthetic documents. No filesystem paths from requests. */
class TreeFixtures : ContentProvider() {
    data class Entry(val id: String, val parent: String, val name: String, val bytes: ByteArray? = null,
                     val type: String = if (bytes == null) Document.MIME_TYPE_DIR else "application/octet-stream")

    companion object {
        @Volatile var entries = emptyList<Entry>()
        val opened = CopyOnWriteArrayList<String>()
    }

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
                       sortOrder: String?): MatrixCursor {
        val id = DocumentsContract.getDocumentId(uri)
        val children = uri.lastPathSegment == "children"
        val cols = projection ?: arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME)
        return MatrixCursor(cols).apply {
            entries.filter { if (children) it.parent == id else it.id == id }.forEach { entry ->
                addRow(cols.map { key ->
                    when (key) {
                        Document.COLUMN_DOCUMENT_ID -> entry.id
                        Document.COLUMN_DISPLAY_NAME -> entry.name
                        Document.COLUMN_MIME_TYPE -> entry.type
                        Document.COLUMN_SIZE -> entry.bytes?.size
                        else -> null
                    }
                })
            }
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        check(mode == "r")
        val id = DocumentsContract.getDocumentId(uri)
        opened += id
        val fixture = entries.singleOrNull { it.id == id }?.bytes ?: throw FileNotFoundException()
        val copy = File(requireNotNull(context).cacheDir, "scan-fixture")
        copy.writeBytes(fixture)
        return ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = entries.firstOrNull { it.id == DocumentsContract.getDocumentId(uri) }?.type
    override fun insert(uri: Uri, values: ContentValues?): Uri? = error("read only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        error("read only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = error("read only")
}
