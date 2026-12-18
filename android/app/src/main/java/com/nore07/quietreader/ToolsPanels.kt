package com.nore07.quietreader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun ConfirmAction(title: String, detail: String, action: String, cancel: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = cancel, title = { Text(title) }, text = { Text(detail) },
        confirmButton = { TextButton(onClick = confirm) { Text(action, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = cancel) { Text("取消") } })
}

@Composable
fun BookInfoPanel(model: ReaderModel, book: Book) {
    var title by rememberSaveable(book.id) { mutableStateOf(book.title) }
    var category by rememberSaveable(book.id) { mutableStateOf(book.category) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val books by model.shelf.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories = books.map { it.category }.filter { it.isNotBlank() }.distinct()
    PanelTitle("整理书籍", model)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(listOf(book.format, book.author, book.chapterTitle).filter { it.isNotBlank() }.joinToString("  ·  "),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        OutlinedTextField(title, { if (it.length <= 200) title = it }, label = { Text("显示书名") },
            modifier = Modifier.fillMaxWidth().testTag("bookTitle"), singleLine = true)
        OutlinedTextField(category, { if (it.length <= 32) category = it }, label = { Text("分类") },
            placeholder = { Text("输入新分类，留空为未分类") },
            modifier = Modifier.fillMaxWidth().testTag("bookCategory"), singleLine = true)
        if (categories.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                categories.forEach { value ->
                    FilterChip(category == value, { category = if (category == value) "" else value }, label = { Text(value) })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { confirm = true }) { Text("移出书架", color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            QuietButton(onClick = { model.updateBook(title, category, false) }, enabled = title.isNotBlank()) { Text("保存") }
        }
    }
    if (confirm) ConfirmAction("移出《" + book.title + "》？",
        "原文件和应用内副本都会保留。重新导入内容相同的书，即可找回进度、书签和笔记。",
        "确认移出", { confirm = false }) {
        confirm = false
        model.updateBook(book.title, book.category, true)
    }
}

@Composable
fun BookmarksPanel(model: ReaderModel, loaded: Loaded) {
    val flow = remember(loaded.book.id) { model.bookmarks(loaded.book.id) }
    val bookmarks by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val current = bookmarks.find { it.chapter == model.position.chapter && it.offset == model.position.offset }
    PanelTitle("书签与笔记", model)
    OutlinedButton(onClick = { model.editMark(current) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
        Icon(if (current == null) Icons.Default.Add else Icons.Default.Edit, null, Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (current == null) "添加当前位置" else "编辑当前位置的书签")
    }
    if (bookmarks.isEmpty()) {
        HintText("还没有书签。保存后可以从这里回到原文。")
    } else {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(bookmarks, key = { it.id }) { mark ->
                Row(Modifier.fillMaxWidth().clickable { model.navigate(mark.positionIn(loaded.doc)) }
                    .padding(start = 22.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(mark.title, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val snippet = mark.note.ifBlank { mark.excerpt.replace('\uFFFC', ' ').trim().ifBlank { "页码书签" } }
                        Text(snippet, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    IconButton(onClick = { model.editMark(mark) }) { Icon(Icons.Default.Edit, "编辑书签") }
                }
                HorizontalDivider(Modifier.padding(horizontal = 22.dp))
            }
        }
    }
}

@Composable
fun EditBookmarkPanel(model: ReaderModel, mark: Bookmark) {
    var note by rememberSaveable(mark.id) { mutableStateOf(mark.note) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val flow = remember(mark.bookId) { model.bookmarks(mark.bookId) }
    val marks by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val existing = marks.any { it.id == mark.id }
    PanelTitle(if (existing) "编辑书签" else "添加书签", model)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(mark.title, fontWeight = FontWeight.Medium)
        if (mark.excerpt.isNotBlank()) Text(mark.excerpt.replace('\uFFFC', ' '), maxLines = 3, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        OutlinedTextField(note, { if (it.length <= Bookmark.NOTE_LIMIT) note = it },
            label = { Text("笔记（选填）") }, minLines = 2, maxLines = 5,
            modifier = Modifier.fillMaxWidth().testTag("bookmarkNote"))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (existing) TextButton(onClick = { confirm = true }) {
                Text("删除书签", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { model.panel = Panel.Bookmarks }) { Text("取消") }
            QuietButton(onClick = { model.putMark(mark.copy(note = note)) }) { Text("保存") }
        }
    }
    if (confirm) ConfirmAction("删除这条书签？", "同时删除这条书签附带的笔记。", "删除", { confirm = false }) {
        confirm = false
        model.removeMark(mark)
    }
}

@Composable
fun HintText(text: String) {
    Text(text, Modifier.padding(horizontal = 22.dp, vertical = 24.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
}

@Composable
fun SearchPanel(model: ReaderModel, doc: Document) {
    val state = model.search
    val hits = state.results.items
    PanelTitle(if (state.query.aliases.isEmpty()) "全书搜索" else "全书搜索 · 含别名", model)
    OutlinedTextField(state.query.word, { if (it.length <= 128) model.find(SearchQuery(it)) },
        modifier = Modifier.padding(horizontal = 18.dp).fillMaxWidth().testTag("searchBox"),
        placeholder = { Text("输入书中的文字") }, singleLine = true,
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = {
            if (state.query.word.isNotEmpty()) IconButton(onClick = model::stopSearch) { Icon(Icons.Default.Close, "清空搜索") }
        })
    when {
        state.query.word.isBlank() -> HintText("输入关键词，搜索本书所有章节。")
        state.running -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(24.dp))
        hits.isEmpty() -> HintText("没有找到相关内容")
        else -> {
            Text(if (state.results.truncated) "显示前 " + hits.size + " 处，请缩小搜索范围" else "找到 " + hits.size + " 处",
                Modifier.padding(start = 22.dp, top = 12.dp), color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
            key(state.query) {
                LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.70f),
                    state = rememberLazyListState(state.selected.coerceAtLeast(0))) {
                    itemsIndexed(hits) { index, hit ->
                        val background = if (index == state.selected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        Column(Modifier.fillMaxWidth().background(background).clickable { model.showResult(index) }
                            .testTag("result$index").padding(horizontal = 22.dp, vertical = 14.dp)) {
                            Text(doc.chapters[hit.position.chapter].title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
                            Text(hit.excerpt, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                fontSize = 15.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                        HorizontalDivider(Modifier.padding(horizontal = 22.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun SearchStrip(model: ReaderModel, modifier: Modifier) {
    val state = model.search
    val count = state.results.items.size
    val i = state.selected
    if (i !in 0 until count) return
    Surface(modifier.fillMaxWidth(), shadowElevation = 6.dp) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { model.showResult(i - 1) }, enabled = i > 0) {
                Icon(Icons.Default.KeyboardArrowUp, "上一个结果")
            }
            TextButton(onClick = { model.panel = Panel.Search }, modifier = Modifier.weight(1f)) {
                val prefix = if (state.query.aliases.isEmpty()) "" else "含别名  "
                Text(prefix + (i + 1) + " / " + count, maxLines = 1)
            }
            IconButton(onClick = { model.showResult(i + 1) }, enabled = i < count - 1) {
                Icon(Icons.Default.KeyboardArrowDown, "下一个结果")
            }
            IconButton(onClick = model::stopSearch) { Icon(Icons.Default.Close, "结束搜索") }
        }
    }
}
