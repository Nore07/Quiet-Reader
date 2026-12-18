package com.nore07.quietreader

import android.app.Application
import android.net.Uri
import android.os.CancellationSignal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ScanStage { Setup, Searching, Results, Importing, Summary }
data class ScanFailure(val file: ScanFile, val reason: String)
data class BatchResult(
    val added: Int = 0, val duplicates: Int = 0, val failures: List<ScanFailure> = emptyList(),
    val remaining: Int = 0, val missingCovers: Int = 0
)

/** Search results and selections survive rotation, but are never written to the shelf or backups. */
class ScanModel(app: Application) : AndroidViewModel(app) {
    private val store = app as QuietApplication
    private val storage = ScanStorage(app)
    private val access = ScanAccess(app, storage)
    private val options = app.getSharedPreferences("scan", Application.MODE_PRIVATE)
    var showCovers by mutableStateOf(options.getBoolean("showCovers", true))
        private set
    var hideShelved by mutableStateOf(options.getBoolean("hideShelved", true))
        private set
    val previews get() = store.scanCovers

    fun enableCovers(enabled: Boolean) {
        showCovers = enabled
        if (!enabled) previews.clear()
        options.edit { putBoolean("showCovers", enabled) }
    }

    fun enableShelfFilter(enabled: Boolean) {
        hideShelved = enabled
        options.edit { putBoolean("hideShelved", enabled) }
    }

    private var signal: CancellationSignal? = null
    private var recentCopies = emptyMap<String, Long>()
    private val empty = ScanReport(emptyList(), ScanProgress(), ScanEnd.Complete)
    var stage by mutableStateOf<ScanStage?>(null)
        private set
    var folders by mutableStateOf<List<FolderGrant>>(emptyList())
        private set
    var enabledFolders by mutableStateOf<Set<Uri>>(emptySet())
        private set
    var formats by mutableStateOf(ScanFormat.all)
        private set
    val supportsShared = access.supportsShared()
    var shared by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
    var progress by mutableStateOf(ScanProgress())
        private set
    var stopping by mutableStateOf(false)
        private set
    var report by mutableStateOf(empty)
        private set
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var imported by mutableStateOf<Set<String>>(emptySet())
        private set
    var batch by mutableStateOf(BatchResult())
        private set
    var importing by mutableIntStateOf(0)
        private set
    var total by mutableIntStateOf(0)
        private set

    private fun foldersJob(autoStart: Boolean = false, block: suspend () -> Unit) {
        if (loading) return
        loading = true
        message = ""
        viewModelScope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                message = "无法访问文件夹，请重新选择或换一个位置"
                return@launch
            }
            finally { loading = false }
            if (autoStart) start()
        }
    }

    fun show() {
        if (stage != null || loading) return
        stage = ScanStage.Setup
        shared = false
        foldersJob {
            val saved = withContext(Dispatchers.IO) { access.savedFolders() }
            folders = (saved + folders.filterNot { it.saved }).distinctBy { it.uri }
            enabledFolders = folders.map { it.uri }.toSet()
        }
    }

    fun addFolder(uri: Uri, autoStart: Boolean = false) = foldersJob(autoStart) {
        val grant = withContext(Dispatchers.IO) { access.rememberFolder(uri) }
        folders = (folders.filterNot { it.uri == uri } + grant)
        enabledFolders = enabledFolders + uri
    }

    fun removeFolder(folder: FolderGrant) = foldersJob {
        withContext(Dispatchers.IO) { access.forgetFolder(folder) }
        folders = folders - folder
        enabledFolders = enabledFolders - folder.uri
    }

    fun toggleFolder(uri: Uri) {
        enabledFolders = if (uri in enabledFolders) enabledFolders - uri else enabledFolders + uri
    }

    fun chooseScope(useShared: Boolean) {
        if (useShared && !supportsShared) return
        shared = useShared
        message = ""
    }

    fun toggleFormat(format: ScanFormat?) {
        formats = when {
            format == null -> ScanFormat.all
            formats == ScanFormat.all -> setOf(format)
            format !in formats -> formats + format
            formats.size > 1 -> formats - format
            else -> formats
        }
    }

    fun needsPermission() = shared && !access.canReadShared()

    fun start() {
        if (loading || stage != ScanStage.Setup) return
        val roots = folders.filter { it.uri in enabledFolders }.map { it.directory }
        if (!shared && roots.isEmpty()) { message = "请先添加或勾选文件夹"; return }
        if (needsPermission()) { message = "未获共享存储权限，你仍可选择指定文件夹"; return }
        val types = formats
        val matchImages = showCovers
        val allVolumes = shared
        search { cancel ->
            val dirs = if (allVolumes) access.volumes() else roots
            if (dirs.isEmpty()) throw IOException()
            storage.scan(dirs, types, cancel, matchCovers = matchImages) { progress = it }
        }
    }

    private fun search(added: Map<String, Long>? = null, collect: (CancellationSignal) -> ScanReport) {
        val compare = hideShelved
        val cancel = CancellationSignal()
        signal = cancel
        progress = ScanProgress()
        stopping = false
        message = ""
        stage = ScanStage.Searching
        viewModelScope.launch {
            try {
                report = withContext(Dispatchers.IO) {
                    val found = collect(cancel)
                    if (!compare || found.files.isEmpty()) return@withContext found
                    val shelf = added ?: withContext(store.io) { store.library.shelfFiles() }
                    found.excludingShelf(shelf, stopped = { cancel.isCanceled }, update = { progress = it }) { file, limit ->
                        storage.fingerprint(file, limit, cancel)
                    }
                }
                progress = report.progress
                if (selected.isNotEmpty()) selected = selected.intersect(report.files.mapTo(hashSetOf()) { it.file.key })
                stage = ScanStage.Results
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                message = "无法读取所选位置，请检查权限或改选文件夹"
                stage = ScanStage.Setup
            } finally {
                signal = null
                stopping = false
            }
        }
    }

    fun stop() {
        stopping = true
        signal?.let { current -> viewModelScope.launch(Dispatchers.IO) { current.cancel() } }
    }

    fun selectable(item: FoundBook) = item.blocked == null && item.file.key !in imported

    fun toggle(items: List<FoundBook>) {
        if (stage != ScanStage.Results) return
        val keys = items.filter(::selectable).map { it.file.key }.toSet()
        selected = if (selected.containsAll(keys)) selected - keys else selected + keys
    }

    fun clearSelection() { selected = emptySet() }

    fun addSelected(bySource: Boolean, keepTextCovers: Boolean = false) {
        if (stage != ScanStage.Results || selected.isEmpty()) return
        // Prefer the best match for naming and classification if several locations hold identical bytes.
        val choices = report.files.filter { it.file.key in selected && selectable(it) }.sortedByDescending { it.score }
        if (choices.isEmpty()) return
        total = choices.size
        importing = 0
        stopping = false
        stage = ScanStage.Importing
        viewModelScope.launch {
            val failures = mutableListOf<ScanFailure>()
            val finished = mutableSetOf<String>()
            val added = mutableMapOf<String, Long>()
            var duplicates = 0
            var missingCovers = 0
            for (item in choices) {
                ensureActive()
                if (stopping) break
                try {
                    val (id, duplicate) = withContext(store.io) {
                        val library = store.library
                        val category = if (bySource) item.origin.label else ""
                        val loaded = library.importBook(item.importName, storage.open(item.file), initialCategory = category)
                        if (hideShelved) added[loaded.book.id] = loaded.source.length()
                        loaded.book.id to loaded.duplicate
                    }
                    if (duplicate) duplicates++
                    finished += item.file.key
                    if (keepTextCovers && showCovers && item.format == ScanFormat.TXT && item.companionImage != null) {
                        val saved = try {
                            store.shelfCovers.keepTextCover(id, previews.load(item))
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { false }
                        if (!saved) missingCovers++
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    val reason = when (e) {
                        is SecurityException -> "读取权限已失效，请重新选择文件夹"
                        is TextDecodingError -> "无法识别编码，请单独导入并选择编码"
                        is IOException -> "文件已移动或无法读写，请检查原件和剩余空间"
                        is IllegalArgumentException -> e.message?.takeIf { it.length < 65 && '/' !in it && '\\' !in it }
                        else -> null
                    }
                    failures += ScanFailure(item.file, reason ?: "无法解析，请检查文件格式或完整性")
                }
                importing++
            }
            if (hideShelved) {
                report = report.withoutKeys(finished)
                recentCopies = added
            } else imported = imported + finished
            selected = selected - finished
            batch = BatchResult(finished.size - duplicates, duplicates, failures, total - importing, missingCovers)
            stage = ScanStage.Summary
            stopping = false
        }
    }

    fun review() {
        if (stage != ScanStage.Summary) return
        val remaining = report
        val added = recentCopies
        recentCopies = emptyMap()
        // Include unselected copies of the newly added books without walking the folders again.
        if (added.isNotEmpty() && remaining.files.isNotEmpty()) search(added) { remaining }
        else stage = ScanStage.Results
    }

    fun leave(close: Boolean) {
        if (stage == ScanStage.Searching || stage == ScanStage.Importing) { stop(); return }
        selected = emptySet()
        imported = emptySet()
        recentCopies = emptyMap()
        previews.clear()
        report = empty
        batch = BatchResult()
        message = ""
        stage = if (close) null else ScanStage.Setup
    }

    override fun onCleared() {
        signal?.cancel()
        previews.clear()
        super.onCleared()
    }
}
