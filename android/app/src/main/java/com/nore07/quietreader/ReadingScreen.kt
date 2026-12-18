package com.nore07.quietreader

import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
    val chunks = remember(chapter) { chunkBounds(chapter.text) }
    val block = segmentAt(chunks, pos.offset)
    val start = chunks[block]
    val end = chunks[block + 1]
    val layout = key(chapter, start, metrics) {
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
    val marks = remember(index, chapter, pageStart, pageEnd) { index.matches(chapter.text, pageStart, pageEnd) }
    val pageRef = remember { arrayOfNulls<PageText>(1) }
    var selection by remember(layout, page) { mutableStateOf<SelectedWords?>(null) }
    BackHandler(selection != null && model.panel == null) { pageRef[0]?.clearSelectionState() }
    val last = endsChapter && pos.chapter == doc.chapters.lastIndex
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
                if (layout != null) {
                    val raw = remember(layout, page) { layout.contents(page) }
                    val displayed = if (raw.hasImages()) key(raw) {
                        produceState(raw) {
                            value = withContext(Dispatchers.IO) { raw.materializeImages() }
                        }.value
                    } else raw
                    val match = model.search.hit?.takeIf { it.position.chapter == pos.chapter }
                    val highlight = if (color.isNight) color.secondaryContainer.toArgb() else 0x97d8a12c.toInt()
                    val contents = remember(displayed, match, marks, color.primary, highlight, pageStart) {
                        if (match == null && marks.isEmpty()) displayed else SpannableString(displayed).apply {
                            marks.forEach { mark ->
                                val a = maxOf(0, mark.start - pageStart)
                                val b = minOf(length, mark.end - pageStart)
                                if (b > a) {
                                    setSpan(UnderlineSpan(), a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    setSpan(ForegroundColorSpan(color.primary.toArgb()), a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                                }
                            }
                            if (match != null) {
                                val a = maxOf(0, match.position.offset - pageStart)
                                val b = minOf(length, match.position.offset + match.length - pageStart)
                                if (b > a) setSpan(BackgroundColorSpan(highlight), a, b, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                    }
                    val ink = color.onBackground.toArgb()
                    AndroidView(
                        factory = { PageText(it) },
                        modifier = Modifier.fillMaxSize().semantics {
                            customActions = listOf(
                                CustomAccessibilityAction("上一页") { turn(-1); true },
                                CustomAccessibilityAction("下一页") { turn(1); true },
                                CustomAccessibilityAction("阅读菜单") { model.menu = true; true }
                            )
                        },
                        update = { view ->
                            pageRef[0] = view
                            view.selectionChanged = { selection = it }
                            view.selectionAction = { words, action ->
                                model.selection(words.text, Position(pos.chapter, pageStart + words.from), action)
                            }
                            view.highlightColor = if (color.isNight) highlight else view.defaultHighlight
                            view.display(contents, metrics, ink)
                            view.turn = ::turn
                            view.tap = { x, y ->
                                val hit = view.hitOffset(x, y)?.plus(pageStart)
                                val link = hit?.let { offset -> chapter.links.firstOrNull { offset in it.start until it.end } }
                                val term = hit?.let { offset -> marks.firstOrNull { offset in it.start until it.end }?.term }
                                when {
                                    model.menu -> model.menu = false
                                    term != null -> model.showTerm(term)
                                    link != null -> {
                                        val target = doc.follow(link.target)
                                        if (target != null) model.navigate(target) else model.notify("未找到书内链接目标")
                                    }
                                    x < area.width * .3f -> turn(-1)
                                    x > area.width * .70f -> turn(1)
                                    else -> model.menu = true
                                }
                            }
                        }
                    )
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clickable { model.menu = !model.menu },
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val chapterPercent = if (endsChapter) 1f else pageStart.toFloat() / chapter.text.length.coerceAtLeast(1)
                Text("本章 " + percent(chapterPercent), fontSize = 12.sp, color = color.onSurfaceVariant)
                Text("全书 " + percent(doc.totalProgress(pos, last)), fontSize = 12.sp, color = color.onSurfaceVariant)
            }
        }
        if (selection != null) {
            SelectionActions(Modifier.align(Alignment.BottomCenter)) { pageRef[0]?.useSelection(it) }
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
