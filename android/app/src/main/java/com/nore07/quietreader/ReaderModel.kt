package com.nore07.quietreader

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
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

enum class Panel {
    Contents, Typeset, Immersion, Encoding, Settings, BookInfo, Bookmarks, EditMark, Search, PageNumber,
    Terms, EditTerm, PickAlias, TermCard, Inherit, Restore, Licenses
}
data class Notice(val message: String, val action: String? = null, val run: (() -> Unit)? = null)
enum class ReadingMode(val label: String) { Curl("仿真翻页"), Scroll("上下滚动") }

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
    @Volatile private var defaults = Appearance.read(prefs)
    var appearance by mutableStateOf(defaults)
        private set
    var readingMode by mutableStateOf(ReadingMode.entries.find { it.name == prefs.getString("readingMode", null) }
        ?: ReadingMode.Curl)
        private set
    private var defaultMode = readingMode
    private var bookPrefix by mutableStateOf("")
    val individual get() = bookPrefix.isNotEmpty()
    internal var immersion by mutableStateOf(Immersion.read(prefs))
        private set
    internal var volumeTurn: ((Int) -> Unit)? = null

    internal fun configure(value: Immersion) {
        immersion = value
        value.save(prefs)
    }

    private fun applyBookStyle(prefix: String) {
        bookPrefix = prefix
        appearance = if (individual) Appearance.read(prefs, prefix).copy(paper = defaults.paper) else defaults
        readingMode = if (individual) ReadingMode.entries.find {
            it.name == prefs.getString(prefix + "readingMode", null)
        } ?: defaultMode else defaultMode
    }

    fun setIndividual(enabled: Boolean) {
        val id = active?.book?.id ?: return
        if (enabled == individual) return
        val prefix = "book.$id."
        if (enabled && !prefs.contains(prefix + "size")) {
            appearance.write(prefs, prefix)
            prefs.edit { putString(prefix + "readingMode", readingMode.name) }
        }
        prefs.edit { putBoolean(prefix + "enabled", enabled) }
        applyBookStyle(if (enabled) prefix else "")
    }

    internal var seekId by mutableLongStateOf(0L)
        private set
    var menu by mutableStateOf(false)
    private var currentPanel by mutableStateOf<Panel?>(null)
    var panelHint by mutableStateOf("")
        private set
    var panel: Panel?
        get() = currentPanel
        set(value) {
            panelHint = ""
            currentPanel = value
        }

    fun reportInPanel(message: String) { panelHint = message }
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
    internal var atEnd by mutableStateOf(false)
        private set
    private var lastScrollSave = 0L
    private var styleChanged = false
    var failureKind: String? = null
        private set

    init {
        viewModelScope.launch {
            try {
                val cached = appearance
                val onDisk = withContext(io) {
                    db.styles().get()?.appearance()?.normalized() ?: cached.also { db.styles().put(it.row()) }
                }
                if (!styleChanged && defaults != onDisk) {
                    defaults = onDisk
                    appearance = if (individual) appearance.copy(paper = onDisk.paper) else onDisk
                    onDisk.write(prefs)
                }
            } catch (e: Exception) { report(e) }
        }
        state.get<String>("active")?.let { open(it) }
    }

    fun notify(message: String, action: String? = null, run: (() -> Unit)? = null) {
        messages.trySend(Notice(message, action, run))
    }

    fun chooseReadingMode(mode: ReadingMode) {
        menu = false
        if (readingMode == mode) return
        readingMode = mode
        if (!individual) defaultMode = mode
        prefs.edit { putString(bookPrefix + "readingMode", mode.name) }
    }

    fun changeStyle(value: Appearance) {
        val next = value.normalized()
        if (appearance == next) return
        appearance = next
        if (individual) {
            next.write(prefs, bookPrefix)
            if (defaults.paper == next.paper) return
        }
        styleChanged = true
        val global = if (individual) defaults.copy(paper = next.paper) else next
        defaults = global
        global.write(prefs)
        store.writes.launch {
            try {
                if (defaults == global) db.styles().put(global.row())
            } catch (_: Exception) { notify("本次排版未能保存") }
        }
    }

    private fun report(error: Exception) {
        if (error is CancellationException) throw error
        failureKind = error.javaClass.simpleName
        val message = when (error) {
            is SecurityException -> "文件未获授权，请重新选择"
            is IOException -> "无法读写文件，请检查文件和剩余空间"
            is IllegalArgumentException -> error.message?.takeIf { it.length < 65 && '/' !in it && '\\' !in it }
                ?: "书籍内容无效，请检查文件"
            else -> "操作失败，已保留原数据"
        }
        if (panel != null) reportInPanel(message) else notify(message)
    }

    private fun loadJob(uri: Uri? = null, task: () -> Loaded) {
        if (working) return
        working = true
        failureKind = null
        viewModelScope.launch {
            try {
                val (loaded, jumps, storedTerms) = withContext(io) {
                    val book = task()
                    Triple(book, library.history(book.book.id), db.terms().list(book.book.id))
                }
                loadEpoch++
                clearTerms()
                terms = storedTerms
                history = jumps
                stopSearch()
                atEnd = false
                position = loaded.book.positionIn(loaded.doc)
                val prefix = "book.${loaded.book.id}."
                applyBookStyle(if (prefs.getBoolean(prefix + "enabled", false)) prefix else "")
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
        seekId++
        val p = loaded.doc.clamp(target)
        if (p != position) {
            position = p
            atEnd = false
            save()
        }
    }

    // A passive scroll must not trigger another programmatic seek or write to Room every frame.
    internal fun scrolledTo(anchor: Position, end: Boolean, settled: Boolean) {
        val loaded = active ?: return
        position = loaded.doc.clamp(anchor)
        atEnd = end
        val now = android.os.SystemClock.uptimeMillis()
        if (settled || now - lastScrollSave >= 1200) {
            lastScrollSave = now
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

    fun foldCorner(anchor: Position) {
        val loaded = active ?: return
        val mark = Bookmark.at(loaded, anchor)
        write({
            db.runInTransaction {
                if (db.notes().list(mark.bookId).none { it.chapter == mark.chapter && it.offset == mark.offset }) {
                    putBookmark(mark)
                }
            }
        })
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
        backupPreview = null
        selectedText = ""
        selectedTerm = null
        inheritFrom = null
        sourceTerms = emptyList()
        editingBook = null
        editingMark = null
        panel = null
    }

    fun closeBook() {
        save()
        clearTerms()
        if (active?.doc?.pdf == true) PdfBook.clear()
        loadEpoch++
        stopSearch()
        history = JumpHistory()
        state.remove<String>("active")
        active = null
        applyBookStyle("")
        dismiss()
        menu = false
    }

    var terms by mutableStateOf<List<Term>>(emptyList())
        private set
    var selectedTerm by mutableStateOf<Term?>(null)
        private set
    var selectedText by mutableStateOf("")
        private set
    var selectionPosition by mutableStateOf(Position())
        private set
    var inheritFrom by mutableStateOf<Book?>(null)
        private set
    var sourceTerms by mutableStateOf<List<Term>>(emptyList())
        private set
    private var undoTicket = 0L
    private var lastUndo by mutableStateOf<AliasUndo?>(null)
    val canUndoAlias: Boolean get() = lastUndo != null

    private fun expireUndo() {
        undoTicket++
        lastUndo = null
    }

    private fun clearTerms() {
        expireUndo()
        selectedText = ""
        selectedTerm = null
        terms = emptyList()
        sourceTerms = emptyList()
        inheritFrom = null
    }

    fun showTerm(term: Term) {
        if (term.bookId != active?.book?.id || term !in terms) return
        selectedTerm = term
        selectedText = ""
        menu = false
        panel = Panel.TermCard
    }

    fun selection(text: String, at: Position, action: TextAction) {
        val loaded = active ?: return
        if (loaded.doc.pdf) return
        val raw = text.trim()
        if (raw.isEmpty()) return
        selectionPosition = loaded.doc.clamp(at)
        selectedText = cleanName(raw)
        selectedTerm = null
        menu = false
        when (action) {
            TextAction.Search -> {
                find(SearchQuery(raw.take(128)))
                panel = Panel.Search
            }
            TextAction.Bookmark -> editMark(Bookmark.at(loaded, selectionPosition))
            TextAction.Create, TextAction.Alias -> {
                val existing = terms.find { item -> item.names().any { it.equals(selectedText, true) } }
                when {
                    selectedText.length > Term.MAX_NAME -> notify("请选取不超过 60 字的称呼")
                    existing != null -> showTerm(existing)
                    action == TextAction.Create -> panel = Panel.EditTerm
                    terms.isEmpty() -> {
                        notify("可以先创建一个词条")
                        panel = Panel.EditTerm
                    }
                    else -> panel = Panel.PickAlias
                }
            }
        }
    }

    fun editTerm(term: Term? = null) {
        selectedTerm = term
        selectedText = ""
        panel = Panel.EditTerm
    }

    fun replaceTerm(value: Term, prior: Term?) {
        if (active?.book?.id != value.bookId) return
        write({ saveTerm(value, prior) }) { saved ->
            expireUndo()
            terms = (terms.filterNot { it.id == saved.id } + saved).sortedBy { it.name }
            if (search.query.aliases.isNotEmpty()) stopSearch()
            showTerm(saved)
        }
    }

    fun removeTerm(term: Term) {
        if (active?.book?.id != term.bookId) return
        write({ dropTerm(term) }) {
            expireUndo()
            terms = terms.filterNot { it.id == term.id }
            if (search.query.aliases.isNotEmpty()) stopSearch()
            selectedTerm = null
            panel = Panel.Terms
        }
    }

    fun addAlias(term: Term) {
        if (term.bookId != active?.book?.id || selectedText.isBlank() || term !in terms) return
        val value = term.copy(aliases = term.aliases + selectedText)
        write({ saveTerm(value, term) }) { saved ->
            terms = terms.map { if (it.id == saved.id) saved else it }
            val undo = AliasUndo(loadEpoch, ++undoTicket, term, saved)
            lastUndo = undo
            dismiss()
            if (search.query.aliases.isNotEmpty()) stopSearch()
            notify("已添加到「" + term.name.take(12) + "」的别名", "撤销") { undoAlias(undo) }
        }
    }

    private fun undoAlias(undo: AliasUndo) {
        val current = terms.find { it.id == undo.after.id }
        if (!undo.allowed(loadEpoch, undoTicket, current) || undo != lastUndo) {
            notify("词条或书籍已变动，无法撤销")
            return
        }
        expireUndo()
        write({ saveTerm(undo.before, undo.after) }) { restored ->
            terms = terms.map { if (it.id == restored.id) restored else it }
            if (selectedTerm?.id == restored.id) selectedTerm = restored
            if (search.query.aliases.isNotEmpty()) stopSearch()
            notify("已撤销这次添加")
        }
    }

    fun findTerm(term: Term) {
        if (term !in terms) return
        find(term.query())
        panel = Panel.Search
    }

    fun chooseSource(book: Book?) {
        inheritFrom = book
        sourceTerms = emptyList()
        panel = Panel.Inherit
        if (book != null) write({ db.terms().list(book.id) }) {
            if (inheritFrom?.id == book.id && panel == Panel.Inherit) sourceTerms = it
        }
    }

    fun copyTerms(selection: List<Term>) {
        val target = active?.book?.id ?: return
        val source = inheritFrom?.id ?: return
        if (selection.isEmpty()) return
        write({ inherit(source, target, selection) to db.terms().list(target) }) { (result, list) ->
            terms = list
            expireUndo()
            inheritFrom = null
            sourceTerms = emptyList()
            panel = Panel.Terms
            reportInPanel("已新增 " + result.accepted.size + " 条，跳过 " + result.skipped.size + " 条")
        }
    }

    var backupPreview by mutableStateOf<BackupPreview?>(null)
        private set
    var operationLabel by mutableStateOf("正在打开书籍")
        private set

    private fun <T> backupJob(label: String, block: () -> T, done: (T) -> Unit) {
        if (working || active != null) return
        operationLabel = label
        working = true
        panelHint = ""
        viewModelScope.launch {
            try {
                done(withContext(io) { block() })
            } catch (e: Exception) {
                report(e)
            } finally {
                working = false
                operationLabel = "正在打开书籍"
            }
        }
    }

    fun exportRecords(uri: Uri) {
        val style = appearance
        backupJob("正在导出阅读记录", {
            val encoded = library.exportBackup(style)
            val out = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
            out.use { it.write(encoded) }
        }) {
            dismiss()
            notify("已导出阅读记录，请另行保管原书")
        }
    }

    fun previewRecords(uri: Uri) {
        backupJob("正在核对备份", {
            val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
            library.previewBackup(input)
        }) { preview ->
            backupPreview = preview
            panel = Panel.Restore
        }
    }

    fun confirmRestore(includeStyle: Boolean) {
        val preview = backupPreview ?: return
        backupJob("正在恢复记录", { library.restoreBackup(preview, includeStyle) }) {
            if (includeStyle) {
                defaults = preview.appearance
                appearance = defaults
                appearance.write(prefs)
            }
            dismiss()
            notify("已恢复 " + preview.matches + " 本，跳过 " + preview.unmatched + " 本")
        }
    }

    override fun onCleared() {
        messages.close()
    }
}
