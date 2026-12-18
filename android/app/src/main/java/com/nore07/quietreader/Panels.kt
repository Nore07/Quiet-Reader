package com.nore07.quietreader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PanelContent(panel: Panel, model: ReaderModel, loaded: Loaded?) {
    when (panel) {
        Panel.Licenses -> {
            PanelTitle("开源许可", model)
            val resources = LocalContext.current.resources
            val notices = remember(resources) {
                resources.openRawResource(R.raw.third_party_notices).bufferedReader().use { it.readText() }
            }
            Text(notices, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.fillMaxWidth()
                .fillMaxHeight(.78f).verticalScroll(rememberScrollState())
                .padding(start = 22.dp, end = 22.dp, bottom = 28.dp))
        }
        Panel.Contents -> if (loaded != null) {
            PanelTitle("目录", model)
            val entries = loaded.doc.contents
            val pos = model.position
            val active = entries.indexOfLast {
                it.position.chapter < pos.chapter || (it.position.chapter == pos.chapter && it.position.offset <= pos.offset)
            }.coerceAtLeast(0)
            LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.76f), state = rememberLazyListState(active)) {
                itemsIndexed(entries) { index, c ->
                    ChoiceRow(c.title, active == index, c.depth) {
                        model.navigate(c.position)
                    }
                }
            }
        }
        Panel.Typeset, Panel.Settings -> {
            PanelTitle(if (panel == Panel.Typeset) "阅读排版" else "设置", model)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 32.dp)) {
                if (panel == Panel.Settings) BackupActions(model)
                AppearanceControls(model)
                if (panel == Panel.Settings) {
                    HorizontalDivider(Modifier.padding(vertical = 14.dp))
                    Text("本地书库", fontWeight = FontWeight.SemiBold)
                    Text("导入时会在应用内保存一份副本，原文件保持不变。卸载前请妥善保存原书和阅读记录。",
                        modifier = Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    val context = LocalContext.current
                    val version = remember(context) {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("静读 " + version, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp)
                        TextButton(onClick = { model.panel = Panel.Licenses }) { Text("开源许可") }
                    }
                }
            }
        }
        Panel.Immersion -> ImmersionPanel(model)
        Panel.PageNumber -> if (loaded != null) PageNumberPanel(model, loaded.doc.chapters.size)
        Panel.Terms -> TermListPanel(model)
        Panel.EditTerm -> if (loaded != null) EditTermPanel(model, loaded.book.id)
        Panel.PickAlias -> TermListPanel(model, picker = true)
        Panel.TermCard -> model.selectedTerm?.let { TermCardPanel(model, it) }
        Panel.Inherit -> InheritPanel(model)
        Panel.Restore -> model.backupPreview?.let { RestorePanel(model, it) }
        Panel.BookInfo -> model.editingBook?.let { BookInfoPanel(model, it) }
        Panel.Bookmarks -> if (loaded != null) BookmarksPanel(model, loaded)
        Panel.EditMark -> model.editingMark?.let { EditBookmarkPanel(model, it) }
        Panel.Search -> if (loaded != null) SearchPanel(model, loaded.doc)
        Panel.Encoding -> {
            PanelTitle("文本编码", model)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
                Text("若出现乱码，请重新选择。更换编码后会从头阅读。", Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                    fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextBook.encodings.forEach { value ->
                    ChoiceRow(if (value == "auto") "自动识别" else value, loaded?.book?.encoding == value) {
                        model.encoding(value)
                        model.dismiss()
                    }
                }
            }
        }
    }
}

@Composable
fun PanelTitle(title: String, model: ReaderModel) {
    Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 21.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        IconButton(onClick = model::dismiss) { Icon(Icons.Default.Close, "关闭面板") }
    }
}

@Composable
fun ChoiceRow(label: String, selected: Boolean, depth: Int = 0, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(if (selected) colors.primaryContainer else colors.surface)
        .clickable(onClick = onClick).heightIn(min = 52.dp)
        .padding(start = (22 + depth * 14).dp, end = 22.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (selected) colors.onPrimaryContainer else colors.onSurface)
        if (selected) Icon(Icons.Default.Check, "当前", tint = colors.onPrimaryContainer)
    }
}

@Composable
fun AppearanceControls(model: ReaderModel) {
    val a = model.appearance
    Text("主题", fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Paper.entries.forEach { paper ->
            FilterChip(selected = a.paper == paper, onClick = { model.changeStyle(a.copy(paper = paper)) },
                label = { Text(paper.display) })
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("字号", Modifier.weight(1f), fontWeight = FontWeight.Medium)
        OutlinedButton(onClick = { model.changeStyle(a.copy(size = a.size - 1)) }, enabled = a.size > 13) {
            Text("减小")
        }
        Text(a.size.toString(), Modifier.padding(horizontal = 14.dp))
        OutlinedButton(onClick = { model.changeStyle(a.copy(size = a.size + 1)) }, enabled = a.size < 34) {
            Text("增大")
        }
    }
    Text("字体", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 12.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BookFont.entries.forEach { font ->
            FilterChip(selected = font == a.font, onClick = { model.changeStyle(a.copy(font = font)) },
                label = { Text(font.display) })
        }
    }
    val exampleFont = when (a.font) {
        BookFont.Sans -> androidx.compose.ui.text.font.FontFamily.SansSerif
        BookFont.Serif -> androidx.compose.ui.text.font.FontFamily.Serif
        BookFont.Medium -> androidx.compose.ui.text.font.FontFamily.SansSerif
    }
    Surface(color = MaterialTheme.colorScheme.background, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("风吹过渡口，夜色渐深。", fontSize = a.size.sp,
            lineHeight = (a.size * a.leading / 100f).sp, fontFamily = exampleFont,
            fontWeight = if (a.font == BookFont.Medium) FontWeight.Medium else FontWeight.Normal,
            letterSpacing = (a.size * a.spacing / 100f).sp,
            modifier = Modifier.padding(horizontal = a.margin.dp, vertical = 12.dp))
    }
    RangeControl("行距", a.leading, 105..225, "%") { model.changeStyle(a.copy(leading = it)) }
    RangeControl("字距", a.spacing, 0..18, "%") { model.changeStyle(a.copy(spacing = it)) }
    RangeControl("段距", a.paragraph, 0..32, "") { model.changeStyle(a.copy(paragraph = it)) }
    RangeControl("边距", a.margin, 8..48, "") { model.changeStyle(a.copy(margin = it)) }
    TextButton(onClick = { model.changeStyle(Appearance()) }) { Text("恢复默认排版与主题") }
}

@Composable
private fun RangeControl(label: String, value: Int, range: IntRange, suffix: String, update: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontWeight = FontWeight.Medium)
        Slider(value.toFloat(), { update(it.toInt()) }, colors = quietSliderColors(),
            valueRange = range.first.toFloat()..range.last.toFloat(),
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
        Text(value.toString() + suffix, fontSize = 14.sp, modifier = Modifier.widthIn(min = 44.dp))
    }
}
