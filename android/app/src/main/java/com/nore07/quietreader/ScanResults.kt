package com.nore07.quietreader

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

@Composable
fun ScanResults(scan: ScanModel) {
    val report = scan.report
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var format by remember { mutableStateOf<ScanFormat?>(null) }
    var grouping by remember { mutableStateOf(ScanGrouping.Priority) }
    var selectedOnly by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var bySource by remember { mutableStateOf(false) }
    var keepTextCovers by remember(confirm) { mutableStateOf(false) }
    var formatMenu by remember { mutableStateOf(false) }
    val selected = scan.selected
    val allowed = if (selectedOnly) selected else null
    val list = rememberLazyListState()
    var source by remember { mutableStateOf<BookOrigin?>(null) }
    val origins = remember(report) { report.files.map { it.origin }.distinct().sortedBy { it.ordinal } }
    val grouped by produceState<List<ScanGroup>?>(null, report, grouping, query, format, allowed, source) {
        val search = query
        val type = format
        val mode = grouping
        val from = source
        value = withContext(Dispatchers.Default) {
            val visible = filterFound(report.files, search, type, allowed)
            scanGroups(if (from == null) visible else visible.filter { it.origin == from }, mode)
        }
    }
    LaunchedEffect(query, format, selectedOnly, grouping, source) { list.scrollToItem(0) }
    val groups = grouped.orEmpty()
    val visible = remember(groups, scan.imported) { groups.flatMap { it.items }.filter(scan::selectable) }
    val allSelected = visible.isNotEmpty() && visible.all { it.file.key in selected }
    val hidden = selected.size - visible.count { it.file.key in selected }
    val density = LocalDensity.current
    val shortWindow = LocalWindowInfo.current.containerSize.height < with(density) { 500.dp.roundToPx() }
    val compact = shortWindow || density.fontScale > 1.3f
    val typing = WindowInsets.ime.getBottom(density) > 0
    val inset = if (shortWindow) 0.dp else 16.dp
    val controls: @Composable () -> Unit = {
        if (report.files.isNotEmpty()) {
            OutlinedTextField(query, { query = it.take(120) }, singleLine = true,
                placeholder = { Text("书名、来源或路径", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                shape = RoundedCornerShape(16.dp), textStyle = LocalTextStyle.current.copy(color = colors.onBackground),
                modifier = Modifier.fillMaxWidth().padding(horizontal = inset).testTag("scanQuery"),
                leadingIcon = {
                    if (query.isEmpty()) Icon(Icons.Default.Search, null, Modifier.size(21.dp))
                    else IconButton(onClick = { query = ""; focus.clearFocus() }) {
                        Icon(Icons.Default.Close, "清空查找", Modifier.size(20.dp))
                    }
                }, trailingIcon = {
                    Box {
                        TextButton(onClick = { focus.clearFocus(); formatMenu = true }) {
                            Text(format?.name ?: "全部", fontSize = 14.sp)
                            Icon(Icons.Default.ArrowDropDown, "筛选格式", Modifier.size(18.dp))
                        }
                        DropdownMenu(expanded = formatMenu, onDismissRequest = { formatMenu = false }) {
                            (listOf(null) + scan.formats).forEach { type ->
                                DropdownMenuItem(text = { Text(type?.name ?: "全部格式") },
                                    onClick = { format = type; formatMenu = false })
                            }
                        }
                    }
                })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = inset, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ScanGrouping.entries.forEach { mode ->
                    ScanChip(mode.label, mode == grouping) {
                        grouping = mode
                        source = null
                        focus.clearFocus()
                    }
                }
            }
            if (grouping == ScanGrouping.Source && origins.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = inset),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    (listOf(null) + origins).forEach { origin ->
                        ScanChip(origin?.label ?: "所有来源", source == origin) { source = origin; focus.clearFocus() }
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!shortWindow) controls()
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("scanResults"), state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 5.dp)) {
            // In landscape the search box and both filter rows can fill the entire viewport.
            if (shortWindow) item(key = "controls") { Column { controls() } }
            if (report.end != ScanEnd.Complete || report.progress.skipped > 0 || report.files.isEmpty()) item {
                val note = when (report.end) {
                    ScanEnd.Limit -> "达到扫描上限，只列出部分结果。请缩小范围后再试。"
                    ScanEnd.Stopped -> "已停止，仅显示已找到的文件。"
                    ScanEnd.Complete -> "已检查 " + report.progress.directories + " 个文件夹。"
                }
                val extra = if (report.progress.skipped > 0) "有 " + report.progress.skipped + " 个位置无法读取。" else ""
                ScanNote(note + extra)
                Spacer(Modifier.height(10.dp))
            }
            if (report.unverified.isNotEmpty()) item {
                ScanNote("有 " + report.unverified.size + " 个文件未能完成核对，已保留在结果中。")
                Spacer(Modifier.height(8.dp))
            }
            if (report.hidden > 0 && report.files.isNotEmpty()) item {
                ScanNote("已隐藏 " + report.hidden + " 个已入架文件")
                Spacer(Modifier.height(6.dp))
            }
            if (report.files.isEmpty()) item {
                Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceVariant) {
                    Column(Modifier.fillMaxWidth().padding(20.dp)) {
                        Text(if (report.hidden > 0) "找到的书都已在书架" else "没找到匹配的电子书",
                            fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        ScanNote(if (report.hidden > 0) "已隐藏 " + report.hidden + " 个已入架文件。可以更换文件夹或关闭「隐藏已入架的书」后重新扫描。"
                            else "可以选择全部可读格式，或把下载、网盘和聊天应用保存文件的位置加入扫描范围。")
                        TextButton(onClick = { scan.leave(false) }) { Text("调整扫描范围") }
                    }
                }
            } else if (grouped == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if (groups.isEmpty()) item {
                ScanNote(if (selectedOnly && selected.isEmpty()) "还没有勾选文件" else "没有符合条件的文件")
                TextButton(onClick = {
                    selectedOnly = false; query = ""; format = null; source = null; focus.clearFocus()
                }) { Text("清除筛选") }
            }
            groups.forEach { group ->
                item(key = "group:" + group.title) {
                    val choices = remember(group, scan.imported) { group.items.filter(scan::selectable) }
                    val checked = choices.isNotEmpty() && choices.all { it.file.key in selected }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(group.title + "  ·  " + group.items.size, Modifier.weight(1f),
                            fontWeight = FontWeight.Bold, fontSize = 16.sp, color = colors.onBackground)
                        if (choices.isNotEmpty()) TextButton(onClick = { scan.toggle(choices) }) {
                            Text(if (checked) "取消整组" else "全选这组")
                        }
                    }
                }
                items(group.items, key = { "file:" + it.file.key }, contentType = { "book" }) { item ->
                    val preview = if (scan.showCovers && item.blocked == null &&
                        (item.format != ScanFormat.TXT || item.companionImage != null)) {
                        val image by produceState<Bitmap?>(null, item, list) {
                            // LazyColumn may compose rows before they are visible. Avoid speculative file reads.
                            val rowKey = "file:" + item.file.key
                            snapshotFlow {
                                !list.isScrollInProgress && list.layoutInfo.visibleItemsInfo.any {
                                    it.key == rowKey
                                }
                            }.collectLatest { onScreen ->
                                if (onScreen && value == null) value = scan.previews.load(item)
                            }
                        }
                        image
                    } else null
                    FoundBookRow(item, preview, selected = item.file.key in selected, imported = item.file.key in scan.imported) {
                        focus.clearFocus()
                        scan.toggle(listOf(item))
                    }
                }
            }
        }
        if (report.files.isNotEmpty() && !typing) Surface(color = colors.surface, tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { scan.toggle(visible); focus.clearFocus() }, enabled = visible.isNotEmpty()) {
                        Text(if (allSelected) "取消全选" else "全选结果")
                    }
                    TextButton(onClick = {
                        selectedOnly = !selectedOnly
                        if (selectedOnly) {
                            query = ""
                            format = null
                            source = null
                        }
                        focus.clearFocus()
                    }) {
                        Text(if (selectedOnly) "查看全部" else "只看已选")
                    }
                    if (selected.isNotEmpty()) TextButton(onClick = { scan.clearSelection(); selectedOnly = false }) {
                        Text("清空选择")
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (!compact) {
                        Text(if (hidden > 0) "另有 $hidden 个已选文件被筛掉" else "可按组多选",
                            color = colors.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    }
                    QuietButton(onClick = { focus.clearFocus(); confirm = true }, enabled = selected.isNotEmpty(),
                        modifier = Modifier.then(if (compact) Modifier.fillMaxWidth() else Modifier.widthIn(min = 154.dp))
                            .heightIn(min = 48.dp).testTag("scanAdd")) {
                        Text("加入书架 (" + selected.size + ")", fontSize = 15.sp)
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, title = { Text("加入 " + selected.size + " 个文件？") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hidden > 0) Text("其中 $hidden 个已选文件不在当前筛选结果中。",
                    fontWeight = FontWeight.Bold, color = colors.primary)
                Text("静读会保存本地副本，按内容去重。已有书籍保留原分类和阅读进度。")
                Row(Modifier.fillMaxWidth().toggleable(bySource, role = Role.Checkbox) { bySource = it }
                    .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(bySource, null)
                    Spacer(Modifier.width(10.dp))
                    Text("按来源设置新书分类")
                }
                ScanNote("来源根据文件夹推测，可在书架上修改。")
                if (scan.showCovers && report.files.any { it.file.key in selected && it.companionImage != null }) {
                    Row(Modifier.fillMaxWidth().toggleable(keepTextCovers, role = Role.Checkbox) { keepTextCovers = it }
                        .padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keepTextCovers, null)
                        Spacer(Modifier.width(10.dp))
                        Text("保存 TXT 同名封面缩略图")
                    }
                    ScanNote("仅为所选书籍在本机保留小图。移出书架后与书籍副本一同保留。")
                }
            }
        },
        confirmButton = { TextButton(onClick = { scan.addSelected(bySource, keepTextCovers); confirm = false }) { Text("确认加入") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("继续挑选") } }
    )
}

@Composable
private fun FoundBookRow(item: FoundBook, preview: Bitmap?, selected: Boolean, imported: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val unavailable = if (imported) "已在书架" else item.blocked
    val accent = when (item.format) {
        ScanFormat.EPUB -> colors.primary
        ScanFormat.TXT -> if (colors.isNight) colors.secondary else Color(0xff355f78)
        ScanFormat.PDF -> if (colors.isNight) colors.tertiary else Color(0xff9c4f36)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp))
        .background(if (selected) colors.primaryContainer else colors.surface)
        .toggleable(selected, enabled = unavailable == null, role = Role.Checkbox) { toggle() }
        .padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(3.dp, 6.dp, 6.dp, 3.dp)
        Box(Modifier.widthIn(min = 52.dp).heightIn(min = 74.dp)
            .background(accent.copy(alpha = if (preview != null) .06f else .12f), shape),
            contentAlignment = Alignment.Center) {
            if (preview != null) {
                Image(bitmap = preview.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                    modifier = Modifier.size(52.dp, 74.dp).clip(shape)
                        .border(0.5.dp, colors.onSurface.copy(alpha = .12f), shape)
                        .testTag("scanArt:" + item.file.name))
            } else {
                Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(58.dp)
                    .background(accent.copy(alpha = .44f), RoundedCornerShape(2.dp)))
                Text(item.format.name, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = accent,
                    modifier = Modifier.padding(horizontal = 5.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.file.name, color = colors.onSurface, fontSize = 16.sp, lineHeight = 21.sp,
                fontWeight = FontWeight.SemiBold)
            // Keep the metadata independent of asynchronous cover arrival so rows don't jump.
            Text(item.format.name + " · " + item.origin.label + " · " + sizeLabel(item.file.size),
                fontSize = 12.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
            Text(unavailable ?: item.reason,
                fontSize = 12.sp, lineHeight = 17.sp, color = when {
                    unavailable != null -> colors.onSurfaceVariant
                    item.recommended -> colors.primary
                    else -> colors.onSurfaceVariant
                })
            Text(item.file.folder, fontSize = 12.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Checkbox(selected, null, enabled = unavailable == null)
    }
}

private fun sizeLabel(size: Long?) = when {
    size == null -> "大小未知"
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "%.1f KiB".format(Locale.ROOT, size / 1024.0)
    else -> "%.1f MiB".format(Locale.ROOT, size / 1048576.0)
}
