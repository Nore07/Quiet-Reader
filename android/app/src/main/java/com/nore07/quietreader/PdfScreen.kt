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

private data class PdfFrame(val bitmap: Bitmap? = null, val ratio: Float = 1f, val failed: Boolean = false)

@Composable
fun PdfScreen(model: ReaderModel, loaded: Loaded) {
    val index = model.position.chapter
    val count = loaded.doc.chapters.size
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var view by remember(index, viewport) { mutableStateOf(PdfView()) }
    var retry by remember(index) { mutableIntStateOf(0) }
    val frame = key(index, viewport, retry) {
        produceState(PdfFrame()) {
            if (viewport.width > 0 && viewport.height > 0) {
                value = try {
                    withContext(Dispatchers.IO) {
                        val file = loaded.source
                        PdfFrame(PdfBook.render(file, index, viewport, PdfView()), PdfBook.ratio(file, index))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    PdfFrame(failed = true)
                }
            }
        }.value
    }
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

    fun turn(direction: Int) {
        val next = index + direction
        if (next in 0 until count) model.jump(Position(next))
        else model.notify(if (direction < 0) "已到第一页" else "已到最后一页")
    }

    BackHandler(view.zoom > 1f && !model.menu && model.panel == null) { view = PdfView() }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().background(MaterialTheme.colorScheme.background)
                .onSizeChanged { viewport = it }.testTag("pdfPage")
                .semantics {
                    contentDescription = "PDF 第 " + (index + 1) + " 页，共 " + count + " 页"
                    customActions = listOf(
                        CustomAccessibilityAction("上一页") { turn(-1); true },
                        CustomAccessibilityAction("下一页") { turn(1); true },
                        CustomAccessibilityAction("阅读菜单") { model.menu = true; true }
                    )
                }
                .pointerInput(index, viewport, frame.ratio) {
                    awaitEachGesture {
                        val first = awaitFirstDown()
                        val start = first.position
                        var transformed = view.zoom > 1f
                        var multi = false
                        var end = start
                        var time = first.uptimeMillis
                        do {
                            val event = awaitPointerEvent()
                            val main = event.changes.firstOrNull { it.id == first.id }
                            if (main != null) {
                                end = main.position
                                time = main.uptimeMillis
                            }
                            if (event.changes.size > 1) multi = true
                            if (multi || view.zoom > 1f) {
                                transformed = true
                                if (event.changes.any { it.pressed && it.previousPressed }) {
                                    val point = event.calculateCentroid(useCurrent = false)
                                    view = view.transform(event.calculateZoom(), event.calculatePan(), point, viewport, frame.ratio)
                                }
                            }
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        val delta = end - start
                        if (!multi && delta.getDistance() < viewConfiguration.touchSlop &&
                            time - first.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                            when {
                                model.menu -> model.menu = false
                                transformed -> model.menu = true
                                end.x < viewport.width * .30f -> turn(-1)
                                end.x > viewport.width * .70f -> turn(1)
                                else -> model.menu = true
                            }
                        } else if (!transformed && abs(delta.x) > 2 * viewConfiguration.touchSlop &&
                            abs(delta.x) > 1.3f * abs(delta.y)) turn(if (delta.x < 0) 1 else -1)
                    }
                }, contentAlignment = Alignment.Center) {
                val page = detailed ?: frame.bitmap
                if (page != null) Image(page.asImageBitmap(), null, modifier = Modifier.fillMaxSize()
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
                    }.testTag("pdfRendered"), contentScale = ContentScale.FillBounds)
                else if (frame.failed) {
                    QuietButton(onClick = { retry++ }) { Text("此页无法显示，点此重试") }
                } else CircularProgressIndicator()
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { model.menu = !model.menu }
                .padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("第 " + (index + 1) + " / " + count + " 页", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.weight(1f))
                if (view.zoom > 1f) TextButton(onClick = { view = PdfView() }) {
                    Text((view.zoom * 100).roundToInt().toString() + "% · 复位")
                } else Text(percent((index + 1f) / count), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(Icons.Default.MoreVert, "阅读菜单", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (model.menu) {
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
                        MenuAction("复位", { Text("1×", fontSize = 18.sp) }) { view = PdfView(); model.menu = false }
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
