package com.nore07.quietreader

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class PdfFrame(val bitmap: Bitmap? = null, val ratio: Float = 2f / 3, val failed: Boolean = false)

@Composable
internal fun pdfFrame(loaded: Loaded, index: Int, viewport: IntSize, retry: Int, strip: Boolean = false): PdfFrame =
    key(index, viewport, retry, strip) {
        produceState(PdfFrame()) {
            if (viewport.width > 0 && viewport.height > 0) {
                value = try {
                    withContext(Dispatchers.IO) {
                        val file = loaded.source
                        val ratio = PdfBook.ratio(file, index)
                        val size = if (strip) IntSize(viewport.width, pdfHeight(viewport, ratio)) else viewport
                        PdfFrame(PdfBook.render(file, index, size, PdfView()), ratio)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    PdfFrame(failed = true)
                }
            }
        }.value
    }

@Composable
private fun PdfImage(
    frame: PdfFrame, view: PdfView, modifier: Modifier = Modifier, detailed: Bitmap? = null
) {
    val page = detailed ?: frame.bitmap
    if (page != null) Image(page.asImageBitmap(), null, modifier = modifier.fillMaxSize()
        .drawWithContent {
            // Keep the original paper color inside the page and use the reader theme outside it.
            val w = minOf(size.width, size.height * frame.ratio) * view.zoom
            val h = w / frame.ratio
            val left = (size.width - w) / 2 + view.pan.x
            val top = (size.height - h) / 2 + view.pan.y
            clipRect(left, top, left + w, top + h) { this@drawWithContent.drawContent() }
        }.graphicsLayer {
            val preview = if (detailed == null) view else PdfView()
            scaleX = preview.zoom
            scaleY = preview.zoom
            translationX = preview.pan.x
            translationY = preview.pan.y
        }, contentScale = ContentScale.FillBounds)
}

@Composable
private fun PdfSheet(
    index: Int, count: Int, view: PdfView = PdfView(), toggle: (() -> Unit)? = null,
    reset: () -> Unit = {}, content: @Composable () -> Unit
) {
    val menu = if (toggle == null) Modifier else Modifier.clickable(onClick = toggle)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(menu)
            .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("第 " + (index + 1) + " / " + count + " 页", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            if (view.zoom > 1f) TextButton(onClick = reset) {
                Text((view.zoom * 100).roundToInt().toString() + "% · 复位")
            } else Text(percent((index + 1f) / count), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(Icons.Default.MoreVert, "阅读菜单", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PdfLeaf(
    model: ReaderModel, loaded: Loaded, index: Int, viewport: IntSize,
    zoom: MutableState<PdfView>, frame: PdfFrame, motion: PageTurn, retry: () -> Unit, turn: (Int) -> Unit
) {
    var view by zoom
    val detailed = if (view.zoom > 1f && frame.bitmap != null) key(index, viewport, view) {
        val current = view
        produceState<Bitmap?>(null) {
            delay(100)
            value = withContext(Dispatchers.IO) {
                try {
                    PdfBook.render(loaded.source, index, viewport, current)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
        }.value
    } else null

    Box(Modifier.fillMaxSize().pointerInput(index, viewport, frame.ratio, motion) {
        awaitEachGesture {
            val first = awaitFirstDown()
            val start = first.position
            var transformed = view.zoom > 1f
            var multi = false
            var end = start
            var time = first.uptimeMillis
            try {
                do {
                    val event = awaitPointerEvent()
                    val main = event.changes.firstOrNull { it.id == first.id }
                    if (main != null) {
                        end = main.position
                        time = main.uptimeMillis
                    }
                    if (event.changes.size > 1) multi = true
                    val delta = end - start
                    if (multi || view.zoom > 1f) {
                        transformed = true
                        motion.finish(0L, cancel = true)
                        if (event.changes.any { it.pressed && it.previousPressed }) {
                            val point = event.calculateCentroid(useCurrent = false)
                            view = view.transform(event.calculateZoom(), event.calculatePan(), point, viewport, frame.ratio)
                        }
                    } else if (!transformed && (motion.drag != null || (abs(delta.x) > viewConfiguration.touchSlop &&
                        abs(delta.x) > 1.3f * abs(delta.y)))) {
                        motion.move(delta.x, delta.y, start.y, viewport.width, viewport.height)
                    }
                    if (main?.isConsumed == true) motion.finish(0L, cancel = true)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                if (motion.drag != null) motion.finish(time - first.uptimeMillis, cancel = transformed)
                else if (!multi && (end - start).getDistance() < viewConfiguration.touchSlop &&
                    time - first.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                    when {
                        model.menu -> model.menu = false
                        transformed -> model.menu = true
                        else -> model.tapArea(end.x / viewport.width, end.y / viewport.height, turn)
                    }
                }
            } finally {
                motion.finish(0L, cancel = true)
            }
        }
    }, contentAlignment = Alignment.Center) {
        if (detailed != null || frame.bitmap != null) {
            PdfImage(frame, view, Modifier.testTag("pdfRendered"), detailed)
        } else if (frame.failed) {
            QuietButton(onClick = retry) { Text("此页无法显示，点此重试") }
        } else CircularProgressIndicator()
    }
}

@Composable
fun PdfScreen(model: ReaderModel, loaded: Loaded) {
    val index = model.position.chapter
    val count = loaded.doc.chapters.size
    val scrolling = model.readingMode == ReadingMode.Scroll
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val zoom = remember(if (scrolling) -1 else index, viewport) { mutableStateOf(PdfView()) }
    val view by zoom
    fun reset() {
        zoom.value = PdfView()
        if (scrolling) model.jump(model.position)
    }
    val feedback = pageFeedback(model)
    val turn: (Int) -> Unit = { direction ->
        val next = index + direction
        if (next in 0 until count) {
            model.jump(Position(next))
            feedback()
        }
        else model.notify(if (direction < 0) "已到第一页" else "已到最后一页")
    }

    val motion = if (scrolling) null else rememberPageTurn(index to viewport, turn)
    VolumePaging(model, view.zoom == 1f) { if (motion?.drag == null) turn(it) }
    var retry by remember(index) { mutableIntStateOf(0) }
    val frame = if (scrolling) null else pdfFrame(loaded, index, viewport, retry)
    val target = index + (motion?.direction ?: 0)
    val adjacent = if (frame?.bitmap != null && view.zoom == 1f && target != index && target in 0 until count) {
        pdfFrame(loaded, target, viewport, 0).takeIf { it.bitmap != null }
    } else null

    val marks = pageMarks(model, loaded)
    BackHandler(view.zoom > 1f && !model.menu && model.panel == null) { reset() }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TurningPaper(motion, adjacent, preview = { leaf ->
            PdfSheet(target, count) { PdfImage(leaf, PdfView()) }
            PageCorner(model, marks.onSheet(Position(target)), interactive = false)
        }) {
            PdfSheet(index, count, view, toggle = { model.menu = !model.menu }, reset = ::reset) {
                Box(Modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.background)
                    .onSizeChanged { viewport = it }.testTag("pdfPage")
                    .semantics {
                        contentDescription = "PDF 第 " + (index + 1) + " 页，共 " + count + " 页"
                        customActions = listOf(
                            CustomAccessibilityAction("上一页") { turn(-1); true },
                            CustomAccessibilityAction("下一页") { turn(1); true },
                            CustomAccessibilityAction("阅读菜单") { model.menu = true; true }
                        )
                    }) {
                    if (scrolling && viewport.width > 0 && viewport.height > 0) {
                        VerticalPdf(model, loaded, viewport, zoom, turn)
                    } else if (frame != null && motion != null) {
                        PdfLeaf(model, loaded, index, viewport, zoom, frame, motion, { retry++ }, turn)
                    }
                }
            }
            if (view.zoom == 1f) PageCorner(model, marks.onSheet(Position(index)), interactive = true)
        }
        if (model.menu) Box(Modifier.matchParentSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            ReaderTop(model, loaded, Modifier.align(Alignment.TopCenter))
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), shadowElevation = 8.dp) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    var preview by remember(index) { mutableStateOf<Float?>(null) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton({ turn(-1) }, enabled = index > 0) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上一页")
                        }
                        Slider((preview ?: index.toFloat()), { preview = it }, colors = quietSliderColors(),
                            valueRange = 0f..(count - 1f).coerceAtLeast(1f),
                            enabled = count > 1, modifier = Modifier.weight(1f).semantics { contentDescription = "PDF 页码" },
                            onValueChangeFinished = {
                                preview?.let { model.navigate(Position(it.roundToInt())) }
                                preview = null
                            })
                        IconButton({ turn(1) }, enabled = index + 1 < count) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下一页")
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MenuAction("跳页", { Text(((preview?.roundToInt() ?: index) + 1).toString(), fontSize = 17.sp) }) {
                            model.panel = Panel.PageNumber
                        }
                        MenuAction("书签", { Icon(Icons.Default.Star, null) }) { model.panel = Panel.Bookmarks }
                        MenuAction("复位", { Text("1×", fontSize = 18.sp) }) { reset(); model.menu = false }
                        MenuAction("收起", { Icon(Icons.Default.KeyboardArrowDown, null) }) { model.menu = false }
                    }
                }
            }
        }
    }
}

@Composable
fun PageNumberPanel(model: ReaderModel, count: Int) {
    var number by rememberSaveable { mutableStateOf("") }
    val target = number.toIntOrNull() ?: 0
    PanelTitle("跳到指定页", model)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(number, { if (it.length <= 5 && it.all(Char::isDigit)) number = it },
            modifier = Modifier.fillMaxWidth().testTag("pageNumber"), singleLine = true,
            label = { Text("页码（1 到 $count）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = number.isNotEmpty() && target !in 1..count)
        QuietButton({ model.navigate(Position(target - 1)) }, enabled = target in 1..count, modifier = Modifier.fillMaxWidth()) {
            Text("前往")
        }
    }
}
