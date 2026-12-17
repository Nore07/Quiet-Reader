package com.nore07.quietreader

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

/** The two enumeration backends share filtering, traversal, duplicate detection and cancellation. */
class ScanStorage(context: Context) {
    private val resolver = context.contentResolver

    fun volume(root: File, label: String): ScanDirectory {
        val location = Uri.fromFile(root.canonicalFile).toString()
        return ScanDirectory(location, location, label)
    }

    fun tree(uri: Uri): ScanDirectory {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT && DocumentsContract.isTreeUri(uri))
        val id = DocumentsContract.getTreeDocumentId(uri)
        val doc = DocumentsContract.buildDocumentUriUsingTree(uri, id)
        val folder = when (uri.authority) {
            "com.android.externalstorage.documents" -> {
                val volume = if (id.startsWith("primary:")) "本机" else "存储卡"
                listOf(volume, id.substringAfter(':', "").trim('/')).filter { it.isNotBlank() }.joinToString("/")
            }
            else -> runCatching {
                resolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "所选文件夹"
        }
        return ScanDirectory(documentKey(uri, id), doc.toString(), folder)
    }

    private fun documentKey(uri: Uri, id: String) = uri.authority + ":" + id

    fun scan(roots: List<ScanDirectory>, formats: Set<ScanFormat>, signal: CancellationSignal,
             update: (ScanProgress) -> Unit): ScanReport =
        walkBooks(roots, formats, stopped = { signal.isCanceled }, update = update) { current, send ->
            val uri = current.location.toUri()
            when (uri.scheme) {
                ContentResolver.SCHEME_FILE -> readDirectory(uri, signal, send)
                ContentResolver.SCHEME_CONTENT -> readTree(uri, signal, send)
                else -> throw IOException()
            }
        }

    private fun readTree(parent: Uri, signal: CancellationSignal, send: (ScanEntry) -> Unit) {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val cursor = resolver.query(uri, columns, null, null, null, signal) ?: throw IOException()
        cursor.use {
            val idCol = it.getColumnIndexOrThrow(columns[0])
            val nameCol = it.getColumnIndexOrThrow(columns[1])
            val mimeCol = it.getColumnIndexOrThrow(columns[2])
            val sizeCol = it.getColumnIndex(columns[3])
            val timeCol = it.getColumnIndex(columns[4])
            while (!signal.isCanceled && it.moveToNext()) {
                val id = it.getString(idCol) ?: continue
                val name = it.getString(nameCol) ?: continue
                val mime = it.getString(mimeCol)
                val doc = DocumentsContract.buildDocumentUriUsingTree(parent, id)
                send(ScanEntry(documentKey(parent, id), doc.toString(), name, mime == Document.MIME_TYPE_DIR,
                    if (sizeCol < 0 || it.isNull(sizeCol)) null else it.getLong(sizeCol), mime,
                    if (timeCol < 0 || it.isNull(timeCol)) 0L else it.getLong(timeCol)))
            }
        }
    }

    private fun checkedFile(uri: Uri): File {
        val path = File(requireNotNull(uri.path))
        if (!path.isAbsolute || path.canonicalFile != path) throw IOException()
        return path
    }

    private fun readDirectory(uri: Uri, signal: CancellationSignal, send: (ScanEntry) -> Unit) {
        Files.newDirectoryStream(checkedFile(uri).toPath()).use { paths ->
            for (path in paths) {
                if (signal.isCanceled) break
                val name = path.fileName.toString()
                if (name.startsWith('.')) continue
                val attributes = try {
                    Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                } catch (_: IOException) { continue } catch (_: SecurityException) { continue }
                if (!attributes.isRegularFile && !attributes.isDirectory) continue
                val location = Uri.fromFile(path.toFile()).toString()
                send(ScanEntry(location, location, name, attributes.isDirectory, attributes.size(),
                    modified = attributes.lastModifiedTime().toMillis()))
            }
        }
    }

    /** Only called for confirmed selections. Never request a writable descriptor for an original. */
    fun open(file: ScanFile): InputStream {
        val uri = file.location.toUri()
        return when (uri.scheme) {
            ContentResolver.SCHEME_CONTENT -> {
                require(DocumentsContract.isTreeUri(uri) && documentKey(uri, DocumentsContract.getDocumentId(uri)) == file.key)
                resolver.openInputStream(uri) ?: throw IOException()
            }
            ContentResolver.SCHEME_FILE -> {
                require(file.key == file.location)
                val path = checkedFile(uri).toPath()
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw IOException()
                Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)
            }
            else -> throw IOException()
        }
    }
}
