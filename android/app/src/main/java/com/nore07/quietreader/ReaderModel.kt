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
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Panel { Contents, Typeset, Encoding, Settings, BookInfo, Bookmarks, EditMark, Search, PageNumber }
data class Notice(val message: String, val action: String? = null, val run: (() -> Unit)? = null)

class ReaderModel(private val app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {
    private val store = app as QuietApplication
    private val db = store.database
    private val io = store.io
    private val library get() = store.library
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
    var editingBook by mutableStateOf<Book?>(null)
        private set
    var editingMark by mutableStateOf<Bookmark?>(null)
        private set
    var history by mutableStateOf(JumpHistory())
        private set
    var search by mutableStateOf(SearchSession())
        private set
    private var searchJob: Job? = null
    private var searchTicket = 0L
    private var loadEpoch = 0L
    private var atEnd = false
    var failureKind: String? = null
        private set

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
        failureKind = error.javaClass.simpleName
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
        failureKind = null
        viewModelScope.launch {
            try {
                val (loaded, jumps) = withContext(io) {
                    val book = task()
                    book to library.history(book.book.id)
                }
                loadEpoch++
                history = jumps
                stopSearch()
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

    private fun <T> write(task: Library.() -> T, onSuccess: (T) -> Unit = {}) {
        val epoch = loadEpoch
        viewModelScope.launch {
            try {
                val result = withContext(io) { library.task() }
                if (epoch == loadEpoch) onSuccess(result)
            } catch (e: Exception) {
                report(e)
            }
        }
    }

    fun editBook(book: Book) {
        editingBook = book
        panel = Panel.BookInfo
    }

    fun updateBook(title: String, category: String, remove: Boolean) {
        val book = editingBook ?: return
        write({ editBook(book.id, title, category, remove) }) {
            dismiss()
            notify(if (remove) "已移出书架，重新导入原书可恢复记录" else "书籍信息已保存")
        }
    }

    private fun updateHistory(value: JumpHistory) {
        val id = active?.book?.id ?: return
        history = value
        write({ saveHistory(id, value) })
    }

    fun navigate(target: Position, keepSearch: Boolean = false) {
        val p = active?.doc?.clamp(target) ?: return
        if (!keepSearch || search.selected < 0) {
            if (p != position) updateHistory(history.push(position))
        }
        if (!keepSearch) stopSearch()
        jump(p)
        menu = false
        dismiss()
    }

    fun stepHistory(ahead: Boolean) {
        val (updated, target) = history.move(position, ahead) ?: return
        updateHistory(updated)
        stopSearch()
        jump(target)
        dismiss()
        menu = false
    }

    fun bookmarks(id: String) = db.notes().observe(id).catch { notify("暂时无法读取书签") }

    fun editMark(mark: Bookmark? = null) {
        val book = active ?: return
        editingMark = mark ?: Bookmark.at(book, position)
        panel = Panel.EditMark
    }

    fun putMark(mark: Bookmark) {
        if (active?.book?.id != mark.bookId) return
        write({ putBookmark(mark) }) {
            editingMark = null
            panel = Panel.Bookmarks
        }
    }

    fun removeMark(mark: Bookmark) {
        if (active?.book?.id != mark.bookId) return
        write({ db.notes().delete(mark.bookId, mark.id) }) {
            editingMark = null
            panel = Panel.Bookmarks
        }
    }

    fun stopSearch() {
        searchTicket++
        searchJob?.cancel()
        search = SearchSession()
    }

    fun find(query: SearchQuery) {
        val doc = active?.doc ?: return
        searchJob?.cancel()
        val ticket = ++searchTicket
        search = SearchSession(query, running = query.word.isNotBlank())
        if (!search.running) return
        searchJob = viewModelScope.launch {
            delay(140)
            val results = withContext(Dispatchers.Default) {
                doc.findAll(query) { ensureActive() }
            }
            if (ticket == searchTicket && active?.doc === doc) {
                search = SearchSession(query, results)
            }
        }
    }

    fun showResult(index: Int) {
        val hit = search.results.items.getOrNull(index) ?: return
        navigate(hit.position, keepSearch = true)
        search = search.copy(selected = index)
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
        store.writes.launch {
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
        editingBook = null
        editingMark = null
        panel = null
    }

    fun closeBook() {
        save()
        if (active?.doc?.pdf == true) PdfBook.clear()
        loadEpoch++
        stopSearch()
        history = JumpHistory()
        state.remove<String>("active")
        active = null
        dismiss()
        menu = false
    }

    override fun onCleared() {
        messages.close()
    }
}
