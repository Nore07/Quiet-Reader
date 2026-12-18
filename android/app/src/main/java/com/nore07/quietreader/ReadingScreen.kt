package com.nore07.quietreader

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ReadingScreen(model: ReaderModel, loaded: Loaded) {
    if (loaded.doc.pdf) {
        PdfScreen(model, loaded)
        return
    }
    val doc = loaded.doc
    val pos = model.position
    val chapter = doc.chapters[pos.chapter]
    val style = model.appearance
    val color = MaterialTheme.colorScheme
    val density = LocalDensity.current
    var area by remember { mutableStateOf(IntSize.Zero) }
    val metrics = PageMetrics(area, style, with(density) { style.size.sp.toPx() },
        with(density) { style.paragraph.dp.roundToPx() })
    val scrolling = model.readingMode == ReadingMode.Scroll
    val chunks = remember(chapter, scrolling) {
        if (scrolling) intArrayOf(0, chapter.text.length) else chunkBounds(chapter.text)
    }
    val block = segmentAt(chunks, pos.offset)
    val start = chunks[block]
    val end = chunks[block + 1]
    val layout = if (scrolling) null else key(chapter, start, metrics) {
        produceState<PageLayout?>(null, chapter, start, metrics) {
            if (metrics.area.width > 0 && metrics.area.height > 0) {
                value = withContext(Dispatchers.Default) { paginate(chapter, start, end, metrics, loaded.source) }
            }
        }.value
    }
    val page = layout?.indexAt(pos.offset) ?: 0
    val pageStart = (layout?.edges?.get(page) ?: 0) + start
    val pageEnd = (layout?.edges?.get(page + 1) ?: 0) + start
    val endsChapter = layout != null && pageEnd == chapter.text.length
    val index = remember(model.terms) { TermIndex(model.terms) }
    val selection = remember(scrolling, metrics) { TextSelection() }
    BackHandler(selection.owner != null && model.panel == null) { selection.owner?.clearSelectionState() }
    val last = if (scrolling) model.atEnd else endsChapter && pos.chapter == doc.chapters.lastIndex
    LaunchedEffect(layout, last) { if (layout != null) model.reachedEnd(last) }

    fun turn(direction: Int) {
        if (layout == null) return
        if (direction > 0) {
            when {
                !endsChapter -> model.jump(Position(pos.chapter, pageEnd))
                !last -> model.jump(Position(pos.chapter + 1))
                else -> model.notify("已到全书末尾")
            }
        } else {
            when {
                page > 0 -> model.jump(Position(pos.chapter, start + layout.edges[page - 1]))
                start > 0 -> model.jump(Position(pos.chapter, start - 1))
                pos.chapter > 0 -> model.jump(Position(pos.chapter - 1, Int.MAX_VALUE))
                else -> model.notify("已到全书开头")
            }
        }
    }

    Box(Modifier.fillMaxSize().background(color.background)) {
        Column(Modifier.fillMaxSize().padding(horizontal = style.margin.dp)
            .padding(bottom = if (model.search.hit != null) 50.dp else 0.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { model.menu = !model.menu },
                verticalAlignment = Alignment.CenterVertically) {
                Text(chapter.title, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = color.onSurfaceVariant)
                Icon(Icons.Default.MoreVert, "阅读菜单", Modifier.size(20.dp), tint = color.onSurfaceVariant)
            }
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { area = it }.testTag("readerPage")) {
                if (scrolling && area.width > 0 && area.height > 0) {
                    key(metrics) { VerticalText(model, loaded, metrics, index, selection) }
                } else if (layout != null) {
                    val raw = remember(layout, page) { layout.contents(page) }
                    ReadableText(model, loaded, metrics, raw, Position(pos.chapter, pageStart), index, selection,
                        Modifier.fillMaxSize(), turn = ::turn)
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { model.menu = !model.menu },
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val chapterPercent = when {
                    endsChapter || last -> 1f
                    scrolling -> doc.progressInChapter(pos)
                    else -> pageStart.toFloat() / chapter.text.length.coerceAtLeast(1)
                }
                Text("本章 " + percent(chapterPercent), fontSize = 12.sp, color = color.onSurfaceVariant)
                Text("全书 " + percent(doc.totalProgress(pos, last)), fontSize = 12.sp, color = color.onSurfaceVariant)
            }
        }
        if (selection.owner != null) {
            SelectionActions(Modifier.align(Alignment.BottomCenter)) { selection.owner?.useSelection(it) }
        } else if (model.search.hit != null && !model.menu) SearchStrip(model, Modifier.align(Alignment.BottomCenter))
        if (model.menu) {
            ReaderTop(model, loaded, Modifier.align(Alignment.TopCenter))
            ReaderBottom(model, loaded, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
fun ReaderTop(model: ReaderModel, loaded: Loaded, modifier: Modifier) {
    Surface(modifier.fillMaxWidth(), shadowElevation = 4.dp) {
        Column {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = model::closeBook) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "回到书架") }
                Text(loaded.book.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = { model.stepHistory(false) }, enabled = model.history.back.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "跳转后退")
                }
                IconButton(onClick = { model.stepHistory(true) }, enabled = model.history.forward.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "跳转前进")
                }
                if (loaded.book.format == "TXT") {
                    TextButton(onClick = { model.panel = Panel.Encoding }) { Text("编码") }
                }
            }
            if (!loaded.doc.pdf) ReadingModePicker(model)
        }
    }
}

@Composable
fun ReaderBottom(model: ReaderModel, loaded: Loaded, modifier: Modifier) {
    val chapter = model.position.chapter
    var preview by remember(chapter) { mutableStateOf<Float?>(null) }
    val progress = preview ?: loaded.doc.progressInChapter(model.position)
    Surface(modifier.fillMaxWidth(), shadowElevation = 8.dp) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = chapter > 0, onClick = { model.navigate(Position(chapter - 1)) }) { Text("上一章") }
                Text(loaded.doc.chapters[chapter].title, Modifier.weight(1f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                TextButton(enabled = chapter < loaded.doc.chapters.lastIndex,
                    onClick = { model.navigate(Position(chapter + 1)) }) { Text("下一章") }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("本章", fontSize = 12.sp)
                Slider(progress, { preview = it }, colors = quietSliderColors(), modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                    .semantics { contentDescription = "本章进度" }, onValueChangeFinished = {
                    preview?.let { model.jump(loaded.doc.withinChapter(chapter, it)) }
                    preview = null
                })
                Text(percent(progress), fontSize = 12.sp)
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceAround) {
                MenuAction("目录", { Icon(Icons.AutoMirrored.Filled.List, null) }) { model.panel = Panel.Contents }
                MenuAction("书签", { Icon(Icons.Default.Star, null) }) { model.panel = Panel.Bookmarks }
                MenuAction("搜索", { Icon(Icons.Default.Search, null) }) { model.panel = Panel.Search }
                MenuAction("词条", { Text("词", fontSize = 18.sp) }) { model.panel = Panel.Terms }
                MenuAction("排版", { Text("Aa", fontSize = 19.sp, lineHeight = 23.sp) }) { model.panel = Panel.Typeset }
                MenuAction("收起", { Icon(Icons.Default.KeyboardArrowDown, null) }) { model.menu = false }
            }
        }
    }
}

@Composable
fun RowScope.MenuAction(label: String, icon: @Composable () -> Unit, action: () -> Unit) {
    Column(Modifier.weight(1f).clickable(onClick = action).padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) { icon() }
        Text(label, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}
