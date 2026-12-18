package com.nore07.quietreader

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.util.lerp

internal class LiftedBook(val book: Book) {
    var image by mutableStateOf<Bitmap?>(null)
    var origin = Offset.Zero
    var size = IntSize.Zero

    fun locate(coordinates: LayoutCoordinates) {
        origin = coordinates.positionInRoot()
        size = coordinates.size
    }
}

@Composable
internal fun ShelfLabel(row: ShelfRow, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        val tint = if (colors.isNight) colors.primary else Color(0xff805832)
        HorizontalDivider(Modifier.weight(1f), color = tint.copy(.23f))
        Row(Modifier.widthIn(max = 228.dp).padding(horizontal = 10.dp)
            .clip(RoundedCornerShape(5.dp)).clickable(onClick = choose)
            .background(tint.copy(.07f)).border(1.dp, tint.copy(.35f), RoundedCornerShape(5.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(4.dp).background(tint.copy(.7f), RoundedCornerShape(2.dp)))
            Text(row.category.ifBlank { "未分类" } + "  ·  " + row.sectionSize + " 本",
                color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(horizontal = 10.dp))
            Box(Modifier.size(4.dp).background(tint.copy(.7f), RoundedCornerShape(2.dp)))
        }
        HorizontalDivider(Modifier.weight(1f), color = tint.copy(.23f))
    }
}

@Composable
internal fun VolumeRow(
    books: List<Book>, columns: Int, width: Dp,
    take: (LiftedBook) -> Unit, organize: (Book) -> Unit, returning: (String) -> Float
) {
    val colors = MaterialTheme.colorScheme
    val height = width * 1.42f
    Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp)) {
        Plank(Modifier.fillMaxWidth().height(height + 32.dp), colors.isNight)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
            books.forEach { book ->
                key(book.id) {
                    val volume = rememberVolume(book)
                    val source = remember { MutableInteractionSource() }
                    val pressed by source.collectIsPressedAsState()
                    val lift by animateFloatAsState(if (pressed) 1f else 0f, tween(100), label = "lift")
                    Column(Modifier.weight(1f).testTag("volume-" + book.id)
                        .combinedClickable(interactionSource = source, indication = null,
                            onClickLabel = "取书阅读", onClick = { take(volume) },
                            onLongClickLabel = "整理书籍", onLongClick = { organize(book) }),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        BoundBook(volume, Modifier.width(width).height(height).onGloballyPositioned(volume::locate)
                            .graphicsLayer {
                                val placing = returning(book.id)
                                translationY = -6.dp.toPx() * lift - 16.dp.toPx() * placing
                                rotationZ = -2.5f * lift + 3f * placing
                                scaleX = 1f + .035f * lift + .09f * placing
                                scaleY = scaleX
                            })
                        Column(Modifier.width(width).padding(top = 22.dp)) {
                            Text(book.title, color = colors.onBackground, fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (book.author.isNotBlank()) {
                                Text(book.author, color = colors.onSurfaceVariant, fontSize = 12.sp,
                                    lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 11.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (book.opened == 0L) "未开始" else percent(book.progress),
                                Modifier.weight(1f), maxLines = 1, color = colors.onSurfaceVariant, fontSize = 12.sp)
                            IconButton(onClick = { organize(book) }, modifier = Modifier.size(38.dp)) {
                                Icon(Icons.Default.MoreVert, "整理《" + book.title + "》", Modifier.size(18.dp),
                                    tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (columns > books.size) Spacer(Modifier.weight((columns - books.size).toFloat()))
        }
    }
}

// The top is foreshortened. The thin end grain stays visible below the books.
@Composable
private fun Plank(modifier: Modifier, night: Boolean) {
    val top = if (night) Color(0xff495460) else Color(0xffe1bd91)
    val face = if (night) Color(0xff303844) else Color(0xffb88251)
    val edge = if (night) Color(0xff222931) else Color(0xff82512f)
    Canvas(modifier) {
        val w = size.width
        val y = size.height - 32.dp.toPx()
        val inset = 8.dp.toPx()
        val depth = 12.dp.toPx()
        val lip = y + 6.dp.toPx()
        val bottom = lip + 8.dp.toPx()
        val shadow = if (night) Color.Black else Color(0xff4e301c)
        drawRect(Brush.verticalGradient(listOf(shadow.copy(0f), shadow.copy(.12f)), y * .4f, y),
            Offset(inset + depth, 0f), Size(w - 2 * (inset + depth), y))
        drawRect(Brush.verticalGradient(listOf(shadow.copy(.26f), shadow.copy(.09f), shadow.copy(0f)), bottom, size.height),
            Offset(inset, bottom), Size(w - inset * 2, size.height - bottom))
        val plane = Path().apply {
            moveTo(inset, lip)
            lineTo(inset + depth, lip - depth)
            lineTo(w - inset - depth, lip - depth)
            lineTo(w - inset, lip)
            close()
        }
        drawPath(plane, Brush.verticalGradient(listOf(face, top), lip - depth, lip))
        drawRect(Brush.verticalGradient(listOf(top, face, edge), lip, bottom),
            Offset(inset, lip), Size(w - 2 * inset, bottom - lip))
        repeat(9) { i ->
            val x = inset + (i * 13 % 45) * .01f * w
            val x2 = w - inset - (i * 7 % 34) * .01f * w
            val at = lip + (.12f + .09f * i) * (bottom - lip)
            val grain = Path().apply {
                moveTo(x, at)
                cubicTo(x + w / 8, at - 2f, x2 - w / 5, at + (i % 3) * 2, x2, at)
            }
            drawPath(grain, (if (i % 3 == 0) top else edge).copy(.38f), style = Stroke(.4.dp.toPx()))
        }
        drawLine((if (night) top else Color(0xffffe5b9)).copy(.72f), Offset(inset, lip),
            Offset(w - inset, lip), 1.dp.toPx())
    }
}

@Composable
internal fun BoundBook(volume: LiftedBook, modifier: Modifier) {
    val night = MaterialTheme.colorScheme.isNight
    val paper = if (night) Color(0xff475362) else Color(0xfffff4d8)
    val shape = RoundedCornerShape(2.dp, 5.dp, 5.dp, 2.dp)
    Box(modifier.shadow(5.dp, shape).clip(shape).background(Color(0xff383539))) {
        Box(Modifier.fillMaxSize().padding(start = 3.dp, top = 2.dp, end = 1.dp, bottom = 1.dp)
            .background(paper, shape).drawBehind {
                repeat(3) { i ->
                    val x = size.width - (i + 1).dp.toPx()
                    drawLine(Color.Black.copy(.27f), Offset(x, 0f), Offset(x, size.height), .35.dp.toPx())
                }
            })
        CoverArt(volume.book, volume.image, Modifier.fillMaxSize().padding(end = 4.dp, bottom = 1.dp)
            .clip(shape).drawWithContent {
                drawContent()
                val shine = Color.White.copy(if (night) .09f else .22f)
                val shade = Color.Black.copy(.26f)
                drawRect(Brush.horizontalGradient(0f to shade, .032f to shine, .063f to Color.Transparent,
                    .078f to shade, .091f to shine, .11f to Color.Transparent,
                    .9f to Color.Transparent, .985f to Color.Black.copy(.08f), 1f to shine))
                drawRect(Brush.verticalGradient(0f to shine, .02f to Color.Transparent,
                    .93f to Color.Transparent, 1f to Color.Black.copy(.14f)))
                if (volume.book.opened > 0) {
                    val flag = Path().apply {
                        val x = size.width * .78f
                        val s = size.width * .115f
                        moveTo(x, 0f); lineTo(x + s, 0f); lineTo(x + s, 1.8f * s)
                        lineTo(x + s / 2, 1.4f * s); lineTo(x, 1.8f * s); close()
                    }
                    drawPath(flag, if (night) Color(0xff536e90) else Color(0xffb44b35))
                    drawPath(flag, shade, style = Stroke(.5.dp.toPx()))
                }
            })
    }
}

/** Keep the same decoded cover and pivot around its binding as the page comes into view. */
@Composable
internal fun OpenVolume(volume: LiftedBook, done: () -> Unit) {
    val travel = remember { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val background = MaterialTheme.colorScheme.background
    LaunchedEffect(volume) {
        if (volume.size.width > 0) travel.animateTo(1f, tween(360))
        done()
    }
    if (volume.size.width == 0) return
    BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
        .clearAndSetSemantics { }.clipToBounds().drawBehind {
            drawRect(background.copy(alpha = (1f - travel.value * 1.35f).coerceIn(0f, 1f)))
        }) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val w = volume.size.width.toFloat()
        val h = volume.size.height.toFloat()
        val target = minOf(width * .96f / w, height * .96f / h)
        val density = androidx.compose.ui.platform.LocalDensity.current
        BoundBook(volume, Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .graphicsLayer {
                val t = travel.value
                val reveal = ((t - .33f) / .67f).coerceIn(0f, 1f)
                val approach = (t * 1.5f).coerceAtMost(1f)
                transformOrigin = TransformOrigin(0f, .5f)
                translationX = lerp(volume.origin.x - origin.x, (width - target * w) / 2, approach)
                translationY = lerp(volume.origin.y - origin.y, (height - h) / 2, approach)
                scaleX = lerp(1f, target, approach)
                scaleY = scaleX
                cameraDistance = width * 3f
                rotationY = -93f * reveal
                alpha = ((1f - reveal) * 4f).coerceAtMost(1f)
            })
    }
}
