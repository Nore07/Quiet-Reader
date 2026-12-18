package com.nore07.quietreader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShelfScreen(model: ReaderModel, books: List<Book>, scan: () -> Unit, add: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var order by rememberSaveable { mutableStateOf(ShelfOrder.Recent) }
    val categories = remember(books) { books.map { it.category }.distinct().sorted() }
    val selected = category?.takeIf { it in categories }
    val visible = remember(books, selected, query, order) { filterShelf(books, query, selected, order) }
    LaunchedEffect(categories) { if (category !in categories) category = null }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("静读", fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = colors.primary)
            Spacer(Modifier.weight(1f))
            if (books.isNotEmpty()) {
                val availableWidth = LocalWindowInfo.current.containerSize.width
                val expandedWidth = with(LocalDensity.current) { (196 + 132 * fontScale).dp.roundToPx() }
                if (availableWidth >= expandedWidth) {
                    TextButton(onClick = scan, enabled = !model.working,
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("扫描找书", fontSize = 14.sp, maxLines = 1)
                    }
                } else {
                    TextButton(onClick = scan, enabled = !model.working, contentPadding = PaddingValues(3.dp),
                        modifier = Modifier.width(52.dp).semantics { contentDescription = "扫描找书" }) {
                        Text("找书", fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
            if (books.isNotEmpty()) IconButton(onClick = {
                filtering = !filtering
                if (!filtering) query = ""
            }) {
                Icon(if (filtering) Icons.Default.Close else Icons.Default.Search,
                    if (filtering) "关闭书架搜索" else "搜索书架", tint = colors.onBackground)
            }
            if (books.isNotEmpty()) IconButton(onClick = add, enabled = !model.working) {
                Icon(Icons.Default.Add, "导入书籍", tint = colors.onBackground)
            }
            IconButton(onClick = { model.panel = Panel.Settings }) {
                Icon(Icons.Default.Settings, "设置", tint = colors.onBackground)
            }
        }
        if (books.isEmpty()) {
            EmptyShelf(model, scan, add)
        } else {
            if (filtering) OutlinedTextField(query, { query = it.take(100) },
                placeholder = { Text("搜索书名或作者") },
                textStyle = LocalTextStyle.current.copy(color = colors.onBackground),
                singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                    .padding(bottom = 12.dp).testTag("shelfQuery"))
            val latest = if (filtering || selected != null) null else books.firstOrNull { it.opened > 0 }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(96.dp), modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(15.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                if (latest != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    ContinueCard(latest) { model.open(latest.id) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (selected == null) "全部书籍" else selected.ifBlank { "未分类" },
                                fontWeight = FontWeight.Bold, fontSize = 18.sp, color = colors.onBackground,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(visible.size.toString() + " 本", fontSize = 13.sp, color = colors.onSurfaceVariant)
                            var sorting by remember { mutableStateOf(false) }
                            Box {
                                TextButton(onClick = { sorting = true }) {
                                    Text(order.label, fontSize = 13.sp)
                                    Icon(Icons.Default.ArrowDropDown, "排序", Modifier.size(18.dp))
                                }
                                DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                                    ShelfOrder.entries.forEach { mode ->
                                        DropdownMenuItem(text = { Text(mode.label) }, onClick = { order = mode; sorting = false })
                                    }
                                }
                            }
                        }
                        if (categories.any { it.isNotBlank() }) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected == null, { category = null }, label = { Text("全部") })
                                categories.forEach { c ->
                                    FilterChip(selected == c, { category = c }, label = { Text(c.ifBlank { "未分类" }) })
                                }
                            }
                        }
                        if (visible.isEmpty()) HintText("这个分类中没有匹配的书")
                    }
                }
                items(visible, key = { it.id }) { book ->
                    Column(Modifier.clip(RoundedCornerShape(6.dp)).combinedClickable(
                        onClick = { model.open(book.id) }, onLongClickLabel = "整理书籍",
                        onLongClick = { model.editBook(book) })) {
                        Cover(book, Modifier.fillMaxWidth().aspectRatio(0.71f))
                        Text(book.title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.onBackground,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 9.dp))
                        if (book.author.isNotBlank()) Text(book.author, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = colors.onSurfaceVariant, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (book.opened == 0L) "未开始" else percent(book.progress), Modifier.weight(1f),
                                fontSize = 12.sp, color = colors.onSurfaceVariant)
                            IconButton(onClick = { model.editBook(book) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.MoreVert, "整理《" + book.title + "》", Modifier.size(18.dp),
                                    tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyShelf(model: ReaderModel, scan: () -> Unit, add: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.widthIn(max = 308.dp).fillMaxWidth().aspectRatio(1.68f)
                .clip(RoundedCornerShape(36.dp))) {
                val (sky, water) = if (colors.isNight) nightCovers.first() else Color(0xff799686) to Color(0xff284d42)
                RiverScene(Modifier.fillMaxSize(), sky, water)
            }
            Spacer(Modifier.height(36.dp))
            Text("书架还是空的", fontSize = 23.sp, color = colors.onBackground, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Text("导入 TXT、EPUB 或 PDF，在本机离线阅读", color = colors.onSurfaceVariant, fontSize = 14.sp)
            Spacer(Modifier.height(32.dp))
            QuietButton(onClick = add, enabled = !model.working, modifier = Modifier.widthIn(min = 184.dp).heightIn(min = 50.dp)) {
                Icon(Icons.Default.Add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("导入书籍", fontSize = 16.sp)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = scan, enabled = !model.working,
                modifier = Modifier.widthIn(min = 184.dp).heightIn(min = 50.dp)) {
                Icon(Icons.Default.Search, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("扫描找书", fontSize = 16.sp)
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = model::sample, enabled = !model.working) {
                Text("试读《渡口来信》", fontSize = 15.sp)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ContinueCard(book: Book, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = open, shape = RoundedCornerShape(22.dp), color = colors.primaryContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(book, Modifier.width(82.dp).height(114.dp))
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text("继续阅读", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.onPrimaryContainer)
                Text(book.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 5.dp))
                Text(book.chapterTitle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(progress = { book.progress }, modifier = Modifier.weight(1f).height(4.dp),
                        color = colors.trackFill, trackColor = colors.primary.copy(alpha = .15f), drawStopIndicator = {})
                    Text(percent(book.progress), Modifier.padding(start = 10.dp), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.width(14.dp))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null,
                Modifier.background(colors.actionFill, CircleShape).padding(6.dp).size(18.dp), tint = colors.actionInk)
        }
    }
}

private val coverPairs = listOf(
    Color(0xff799686) to Color(0xff244b40), Color(0xffb67e64) to Color(0xff703f39),
    Color(0xff849fba) to Color(0xff354662), Color(0xff957f9a) to Color(0xff54445f),
    Color(0xffb09a66) to Color(0xff635330), Color(0xff59978f) to Color(0xff194e51)
)

private val nightCovers = listOf(
    Color(0xff354b65) to Color(0xff142333), Color(0xff475361) to Color(0xff1c2530),
    Color(0xff36425c) to Color(0xff181f33), Color(0xff414860) to Color(0xff202437),
    Color(0xff3f5160) to Color(0xff192730), Color(0xff364959) to Color(0xff101c28)
)

@Composable
fun Cover(book: Book, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val pairs = if (colors.isNight) nightCovers else coverPairs
    val (light, deep) = pairs[book.id.take(2).toInt(16) % pairs.size]
    val dir = LocalContext.current.filesDir
    val cover by produceState<android.graphics.Bitmap?>(null, book.id, book.cover) {
        if (book.cover.isNotEmpty()) {
            value = withContext(Dispatchers.IO) { EpubImages.decode(File(dir, "books/" + book.id), book.cover, 320, 460) }
        }
    }
    Box(modifier.clip(RoundedCornerShape(4.dp, 9.dp, 9.dp, 4.dp))) {
        if (cover != null) {
            Image(cover!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            return@Box
        }
        RiverScene(Modifier.fillMaxSize(), light, deep)
        Box(Modifier.fillMaxHeight().width(9.dp).background(Brush.horizontalGradient(
            listOf(Color.Black.copy(.22f), Color.White.copy(.13f), Color.Transparent))))
        Text(book.format, Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 7.dp),
            fontSize = 9.sp, color = if (colors.isNight) colors.onPrimaryContainer else Color.White.copy(.9f),
            fontWeight = FontWeight.Medium)
        Text(book.title, Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 6.dp, bottom = 12.dp),
            fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (colors.isNight) colors.onSecondaryContainer else Color(0xfffff7e4))
    }
}

@Composable
private fun RiverScene(modifier: Modifier, light: Color, deep: Color) {
    val night = MaterialTheme.colorScheme.isNight
    val horizon = if (night) Color(0xff576a81) else Color(0xffedd9b3)
    val moonlight = Color(0xffa2b4cc)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(light, horizon, deep), endY = h * .94f))
        drawCircle(if (night) moonlight else Color(0xffffe7ac), minOf(w, h) * .105f, Offset(w * .7f, h * .27f))
        fun hill(y: Float, z: Float, color: Color, reverse: Boolean) {
            val path = Path().apply {
                val x = if (reverse) w else 0f
                val dx = if (reverse) -w else w
                moveTo(x, h * y)
                cubicTo(x + dx * .19f, h * (y - .16f), x + dx * .23f, h * (y + .11f), x + dx * .56f, h * z)
                cubicTo(x + dx * .77f, h * (z - .08f), x + dx * .86f, h * (z + .05f), x + dx, h * (z + .03f))
                lineTo(x + dx, h); lineTo(x, h); close()
            }
            drawPath(path, color)
        }
        hill(.32f, .42f, light.copy(.66f), false)
        hill(.4f, .51f, deep.copy(.57f), true)
        hill(.48f, .60f, deep.copy(.86f), false)
        drawRect(Brush.verticalGradient(listOf(light, deep), h * .58f, h * .91f),
            Offset(0f, h * .58f), size.copy(height = h * .42f))
        repeat(14) { i ->
            val x = w * (.7f + ((i * 7 % 11) - 5) * .018f)
            val y = h * (.60f + .017f * i)
            drawLine((if (night) moonlight else Color(0xffffeabe)).copy(.52f - i * .026f), Offset(x - w * .045f, y),
                Offset(x + w * .04f, y), (h * .005f).coerceAtLeast(1f))
        }
        if (w > h) {
            val boat = Path().apply {
                moveTo(.21f*w,.72f*h)
                quadraticTo(.31f*w,.75f*h,.41f*w,.71f*h)
                lineTo(.38f*w,.76f*h); lineTo(.245f*w,.76f*h); close()
            }
            drawPath(boat, deep)
            drawLine(deep, Offset(.31f*w,.72f*h), Offset(.31f*w,.46f*h), w*.006f)
            val sail = Path().apply {
                moveTo(.3f*w,.49f*h); lineTo(.3f*w,.69f*h)
                quadraticTo(.24f*w,.69f*h,.22f*w,.67f*h); close()
            }
            drawPath(sail, if (night) moonlight else Color(0xfffcf1d4))
            drawLine((if (night) moonlight else Color.White).copy(.45f), Offset(.24f*w,.79f*h), Offset(.37f*w,.79f*h), h*.005f)
        }
    }
}

fun percent(fraction: Float): String = (if (fraction >= 1f) 100 else (fraction * 100).roundToInt().coerceIn(0, 99)).toString() + "%"
