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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Only the isolated QA process can see these synthetic documents. No filesystem paths from requests. */
class TreeFixtures : ContentProvider() {
    data class Entry(val id: String, val parent: String, val name: String, val bytes: ByteArray? = null,
                     val type: String = if (bytes == null) Document.MIME_TYPE_DIR else "application/octet-stream",
                     val pipe: Boolean = false, val waitFor: CountDownLatch? = null,
                     val reportedSize: Long? = bytes?.size?.toLong(), val denied: Boolean = false)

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
                        Document.COLUMN_SIZE -> entry.reportedSize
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
        val entry = entries.singleOrNull { it.id == id } ?: throw FileNotFoundException()
        if (entry.denied) throw SecurityException()
        val fixture = entry.bytes ?: throw FileNotFoundException()
        if (entry.pipe) {
            // Espresso waits for openPipeHelper's AsyncTask. An external provider can keep
            // writing while the UI is interactive, so use an independent writer in this fixture.
            val (input, output) = ParcelFileDescriptor.createPipe()
            thread(name = "scan-fixture", isDaemon = true) {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(output).use {
                        entry.waitFor?.await(8, TimeUnit.SECONDS)
                        it.write(fixture)
                    }
                } catch (_: java.io.IOException) { /* Cancelled by the reader. */ }
            }
            return input
        }
        val copy = File.createTempFile("scan-fixture", ".bin", requireNotNull(context).cacheDir)
        return try {
            copy.writeBytes(fixture)
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally { copy.delete() }
    }

    override fun getType(uri: Uri) = entries.firstOrNull { it.id == DocumentsContract.getDocumentId(uri) }?.type
    override fun insert(uri: Uri, values: ContentValues?): Uri? = error("read only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        error("read only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = error("read only")
}
