package com.nore07.quietreader

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Panel { Contents, Typeset, Encoding, Settings }
data class Notice(val message: String, val action: String? = null, val run: (() -> Unit)? = null)

class ReaderModel(private val app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val db = ReaderDatabase.open(app)
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val library by lazy { Library(File(app.filesDir, "books"), db) }
    private val prefs = app.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private val messages = Channel<Notice>(Channel.BUFFERED)
    val notices = messages.receiveAsFlow()
    val shelf = db.books().shelf().catch { notify("无法读取书架，原数据已保留") }

    var active by mutableStateOf<Loaded?>(null)
        private set
    var position by mutableStateOf(Position())
        private set
    var appearance by mutableStateOf(Appearance.read(prefs))
        private set
    var menu by mutableStateOf(false)
    var panel by mutableStateOf<Panel?>(null)
    var working by mutableStateOf(false)
        private set
    var pendingText by mutableStateOf<Uri?>(null)
    private var atEnd = false

    init {
        state.get<String>("active")?.let { open(it) }
    }

    fun notify(message: String, action: String? = null, run: (() -> Unit)? = null) {
        messages.trySend(Notice(message, action, run))
    }

    fun changeStyle(value: Appearance) {
        appearance = value.normalized()
        appearance.write(prefs)
    }

    private fun report(error: Exception) {
        if (error is CancellationException) throw error
        notify(when (error) {
            is SecurityException -> "文件未获授权，请重新选择"
            is IOException -> "无法读写文件，请检查文件和剩余空间"
            is IllegalArgumentException -> error.message?.takeIf { it.length < 65 && '/' !in it && '\\' !in it }
                ?: "书籍内容无效，请检查文件"
            else -> "操作失败，已保留原数据"
        })
    }

    private fun loadJob(uri: Uri? = null, task: () -> Loaded) {
        if (working) return
        working = true
        viewModelScope.launch {
            try {
                val loaded = withContext(io) { task() }
                atEnd = false
                position = loaded.book.positionIn(loaded.doc)
                active = loaded
                state["active"] = loaded.book.id
                menu = false
                panel = null
                pendingText = null
                save()
                if (loaded.duplicate) notify("这本书已在书架，已恢复阅读位置")
                else if (loaded.doc.mixedLayout) notify("书中部分页面按图文顺序显示，版式可能与原书不同")
            } catch (decode: TextDecodingError) {
                if (uri != null) {
                    pendingText = uri
                    panel = Panel.Encoding
                }
                report(decode)
            } catch (e: Exception) {
                report(e)
            } finally {
                working = false
            }
        }
    }

    fun importUri(uri: Uri, encoding: String = "auto") = loadJob(uri) {
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "未命名书籍.txt"
        val input = resolver.openInputStream(uri) ?: throw IOException()
        library.importBook(name, input, encoding)
    }

    fun open(id: String) = loadJob { library.load(id) }
    fun importStream(name: String, source: () -> InputStream) = loadJob {
        library.importBook(name, source()).copy(duplicate = false)
    }
    fun sample() = importStream("渡口来信.txt") { app.resources.openRawResource(R.raw.sample) }

    fun encoding(name: String) {
        val pending = pendingText
        val id = active?.book?.id
        if (pending != null) importUri(pending, name)
        else if (id != null) loadJob { library.changeEncoding(id, name) }
    }

    fun jump(target: Position) {
        val loaded = active ?: return
        val p = loaded.doc.clamp(target)
        if (p != position) {
            position = p
            atEnd = false
            save()
        }
    }

    fun reachedEnd(reached: Boolean) {
        if (atEnd != reached) {
            atEnd = reached
            save()
        }
    }

    fun save() {
        val loaded = active ?: return
        val anchor = position
        val last = atEnd
        viewModelScope.launch(io) {
            try {
                library.save(loaded.book.id, loaded.doc, anchor, last)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                notify("阅读位置保存失败，请检查手机剩余空间")
            }
        }
    }

    fun dismiss() {
        pendingText = null
        panel = null
    }

    fun closeBook() {
        save()
        state.remove<String>("active")
        active = null
        dismiss()
        menu = false
    }

    override fun onCleared() {
        messages.close()
        db.close()
    }
}
