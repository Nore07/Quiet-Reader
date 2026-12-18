package com.nore07.quietreader

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    // Ink and paper change independently. Keep the current text view and hit targets
    // mounted when only the palette changes.
    val layoutStyle = remember(style) { style.copy(paper = Paper.System) }
    val metrics = PageMetrics(area, layoutStyle, with(density) { style.size.sp.toPx() },
        with(density) { style.paragraph.dp.roundToPx() })
    val scrolling = model.readingMode == ReadingMode.Scroll
    val pages = remember(loaded, metrics) { Pagination(loaded, metrics) }
    val layout = if (scrolling) null else pages.at(pos)
    val start = layout?.start ?: 0
    val page = layout?.indexAt(pos.offset) ?: 0
    val pageStart = (layout?.edges?.get(page) ?: 0) + start
    val pageEnd = (layout?.edges?.get(page + 1) ?: 0) + start
    val endsChapter = layout != null && pageEnd == chapter.text.length
    val index = remember(model.terms) { TermIndex(model.terms) }
    val selection = remember(scrolling, metrics) { TextSelection() }
    BackHandler(selection.owner != null && model.panel == null) { selection.owner?.clearSelectionState() }
    val last = if (scrolling) model.atEnd else endsChapter && pos.chapter == doc.chapters.lastIndex
    LaunchedEffect(layout, last) { if (layout != null) model.reachedEnd(last) }

    val before = when {
        layout == null -> null
        page > 0 -> Position(pos.chapter, start + layout.edges[page - 1])
        start > 0 -> Position(pos.chapter, start - 1)
        pos.chapter > 0 -> doc.clamp(Position(pos.chapter - 1, Int.MAX_VALUE))
        else -> null
    }
    val after = when {
        layout == null || last -> null
        endsChapter -> Position(pos.chapter + 1)
        else -> Position(pos.chapter, pageEnd)
    }
    val startPosition = Position(pos.chapter, pageStart)
    val previous = pages.preview(model, loaded, before, index)
    val next = pages.preview(model, loaded, after, index)
    // At a block boundary 'before' only locates the last character. Once measured, use
    // the real page start for both the printed progress and the saved reading position.
    val previousStart by rememberUpdatedState(if (page > 0) before else previous?.start)
    var waitingForPrevious by remember(pages, startPosition, scrolling) { mutableStateOf(false) }
    val feedback = pageFeedback(model)
    if (waitingForPrevious && previous != null) LaunchedEffect(previous.start) {
        waitingForPrevious = false
        model.jump(previous.start)
        feedback()
    }
    val turn: (Int) -> Unit = { direction ->
        val destination = if (direction > 0) after else previousStart
        when {
            destination != null -> {
                model.jump(destination)
                feedback()
            }
            direction < 0 && before != null -> waitingForPrevious = true
            else -> model.notify(if (direction > 0) "已到全书末尾" else "已到全书开头")
        }
    }
    val motion = if (layout != null) rememberPageTurn(startPosition to metrics, turn) else null
    VolumePaging(model, motion != null && selection.owner == null) {
        if (motion?.drag == null) turn(it)
    }
    val marks = pageMarks(model, loaded)
    val adjacent = if (motion?.direction == 1) next else previous
    Box(Modifier.fillMaxSize().background(color.background)) {
        TurningPaper(motion, adjacent, preview = { leaf ->
            TextSheet(model, doc, leaf.start, leaf.start.offset, leaf.endsChapter, interactive = false) {
                Canvas(Modifier.fillMaxSize()) {
                    clipRect { leaf.lines.draw(drawContext.canvas.nativeCanvas) }
                }
            }
            PageCorner(model, marks.onSheet(leaf.start, leaf.end), interactive = false)
        }) {
            TextSheet(model, doc, pos, pageStart, endsChapter, interactive = true) {
                Box(Modifier.fillMaxSize().onSizeChanged { area = it }.testTag("readerPage")) {
                    if (scrolling && area.width > 0 && area.height > 0) {
                        key(metrics) { VerticalText(model, loaded, metrics, index, selection) }
                    } else if (layout != null) {
                        val raw = remember(layout, page) { layout.contents(page) }
                        ReadableText(model, loaded, metrics, raw, startPosition, index, selection,
                            Modifier.fillMaxSize(), motion, turn = turn)
                    }
                }
            }
            if (scrolling || layout != null) {
                val mark = if (scrolling) marks.onSheet(pos) else marks.onSheet(startPosition, pageEnd)
                PageCorner(model, mark, interactive = selection.owner == null)
            }
        }
        Box(Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (selection.owner != null) {
                SelectionActions(Modifier.align(Alignment.BottomCenter)) { selection.owner?.useSelection(it) }
            } else if (model.search.hit != null && !model.menu) SearchStrip(model, Modifier.align(Alignment.BottomCenter))
            if (model.menu) {
                ReaderTop(model, loaded, Modifier.align(Alignment.TopCenter))
                ReaderBottom(model, loaded, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

@Composable
private fun TextSheet(
    model: ReaderModel, doc: Document, pos: Position, pageStart: Int, endsChapter: Boolean,
    interactive: Boolean, content: @Composable () -> Unit
) {
    val chapter = doc.chapters[pos.chapter]
    val scrolling = model.readingMode == ReadingMode.Scroll
    val last = if (scrolling) model.atEnd else endsChapter && pos.chapter == doc.chapters.lastIndex
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val menu = if (interactive) Modifier.clickable { model.menu = !model.menu } else Modifier
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(horizontal = model.appearance.margin.dp)
        .padding(bottom = if (model.search.hit != null) 50.dp else 0.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).then(menu),
            verticalAlignment = Alignment.CenterVertically) {
            val inset = if (model.immersion.corners) (32 - model.appearance.margin).coerceAtLeast(0) else 0
            Text(chapter.title, Modifier.weight(1f).padding(start = inset.dp), fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = color)
            Icon(Icons.Default.MoreVert, "阅读菜单", Modifier.size(20.dp), tint = color)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).then(menu),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val chapterPercent = when {
                endsChapter || last -> 1f
                scrolling -> doc.progressInChapter(pos)
                else -> pageStart.toFloat() / chapter.text.length.coerceAtLeast(1)
            }
            Text("本章 " + percent(chapterPercent), fontSize = 12.sp, color = color)
            Text("全书 " + percent(doc.totalProgress(pos, last)), fontSize = 12.sp, color = color)
        }
    }
}

@Composable
fun ReaderTop(model: ReaderModel, loaded: Loaded, modifier: Modifier) {
    val window = LocalWindowInfo.current.containerSize
    val inline = window.width > window.height && window.width >= with(LocalDensity.current) { 580.dp.roundToPx() }
    Surface(modifier.fillMaxWidth(), shadowElevation = 4.dp) {
        Column {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = model::closeBook) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "回到书架") }
                Text(loaded.book.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium)
                if (inline) ReadingModePicker(model, inline = true)
                IconButton(onClick = { model.stepHistory(false) }, enabled = model.history.back.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "跳转后退")
                }
                IconButton(onClick = { model.stepHistory(true) }, enabled = model.history.forward.isNotEmpty()) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "跳转前进")
                }
                TextButton(onClick = { model.panel = Panel.Immersion }) { Text("沉浸") }
                if (loaded.book.format == "TXT") {
                    TextButton(onClick = { model.panel = Panel.Encoding }) { Text("编码") }
                }
            }
            if (!inline) ReadingModePicker(model)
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
