package com.nore07.quietreader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
fun SelectionActions(modifier: Modifier, choose: (TextAction) -> Unit) {
    Surface(modifier.fillMaxWidth(), shadowElevation = 6.dp) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            TextAction.entries.forEach { action ->
                TextButton(onClick = { choose(action) }, modifier = Modifier.testTag("select" + action.name)) {
                    Text(action.label)
                }
            }
        }
    }
}

@Composable
fun TermListPanel(model: ReaderModel, picker: Boolean = false) {
    var query by rememberSaveable(picker) { mutableStateOf("") }
    val matches = remember(model.terms, query) { filterTerms(model.terms, query) }
    PanelTitle(if (picker) "为「" + model.selectedText + "」选择词条" else "本书词条", model)
    if (!picker) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = { model.editTerm() }, Modifier.weight(1f)) { Text("新建词条") }
            OutlinedButton(onClick = { model.chooseSource(null) }, Modifier.weight(1f)) { Text("跨书继承") }
        }
    }
    if (model.terms.isEmpty()) {
        HintText("长按正文选择人名或地名，点「建词条」写下说明。再次选中其他称呼时，可以把它加为别名。")
    } else {
        OutlinedTextField(query, { query = it.take(100) }, singleLine = true,
            placeholder = { Text("搜索主名、别名或说明") }, leadingIcon = { Icon(Icons.Default.Search, null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp).testTag("termFilter"))
        if (matches.isEmpty()) HintText("没有匹配的词条")
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            items(matches, key = { it.id }) { term ->
                Row(Modifier.fillMaxWidth().clickable {
                    if (picker) model.addAlias(term) else model.showTerm(term)
                }.padding(start = 22.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(term.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (term.aliases.isNotEmpty()) Text(term.aliases.joinToString(" · "), fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (term.note.isNotBlank()) Text(term.note, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (!picker) IconButton(onClick = { model.findTerm(term) }) {
                        Icon(Icons.Default.Search, "查找「" + term.name + "」")
                    }
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
            }
        }
    }
}

@Composable
fun TermCardPanel(model: ReaderModel, term: Term) {
    PanelTitle(term.name, model)
    Column(Modifier.verticalScroll(rememberScrollState()).fillMaxWidth()
        .padding(start = 22.dp, end = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (term.aliases.isNotEmpty()) Text("别名  " + term.aliases.joinToString(" · "),
            color = MaterialTheme.colorScheme.primary, fontSize = 15.sp)
        Text(term.note.ifBlank { "还没有写说明" }, fontSize = 17.sp, lineHeight = 27.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { model.editTerm(term) }) { Text("编辑") }
            TextButton(onClick = { model.panel = Panel.Terms }) { Text("全部词条") }
            Spacer(Modifier.weight(1f))
            QuietButton(onClick = { model.findTerm(term) }) {
                Icon(Icons.Default.Search, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("查全书")
            }
        }
    }
}

@Composable
fun EditTermPanel(model: ReaderModel, bookId: String) {
    val previous = model.selectedTerm
    var name by rememberSaveable(previous?.id) { mutableStateOf(previous?.name ?: model.selectedText) }
    var note by rememberSaveable(previous?.id) { mutableStateOf(previous?.note.orEmpty()) }
    var aliases by rememberSaveable(previous?.id) { mutableStateOf(previous?.aliases?.joinToString("；").orEmpty()) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    val candidate = (previous ?: remember(bookId) { Term(bookId, "") }).copy(
        name = cleanName(name), aliases = parseAliases(aliases), note = note)
    val problem = if (name.isBlank()) null else try {
        validateTerm(candidate, model.terms)
        null
    } catch (e: IllegalArgumentException) { e.message }
    PanelTitle(if (previous == null) "新建词条" else "编辑词条", model)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(name, { if (it.length <= Term.MAX_NAME) name = it }, label = { Text("主名") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("termName"))
        OutlinedTextField(aliases, { if (it.length <= 3700) aliases = it }, label = { Text("别名（以分号或换行分隔）") },
            maxLines = 4, modifier = Modifier.fillMaxWidth().testTag("termAliases"))
        OutlinedTextField(note, { if (it.length <= Term.MAX_NOTE) note = it }, label = { Text("说明") },
            minLines = 3, maxLines = 7, modifier = Modifier.fillMaxWidth().testTag("termNote"))
        if (problem != null) Text(problem, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (previous != null) TextButton(onClick = { confirm = true }) {
                Text("删除词条", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = model::dismiss) { Text("取消") }
            QuietButton(onClick = { model.replaceTerm(candidate, previous) }, enabled = name.isNotBlank() && problem == null) {
                Text("保存")
            }
        }
    }
    if (previous != null && confirm) ConfirmAction("删除词条？", "本书中相应的主名和别名标记将一起移除，原文保持不变。",
        "删除", { confirm = false }) { confirm = false; model.removeTerm(previous) }
}

@Composable
fun InheritPanel(model: ReaderModel) {
    val books by model.shelf.collectAsStateWithLifecycle(initialValue = emptyList())
    val source = model.inheritFrom
    PanelTitle(if (source == null) "从哪本书继承" else "选择要继承的词条", model)
    if (source == null) {
        val choices = books.filter { it.id != model.active?.book?.id && it.format != "PDF" }
        if (choices.isEmpty()) HintText("请先在书架上添加另一本 TXT 或 EPUB。")
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
            items(choices, key = { it.id }) { book ->
                ChoiceRow(book.title + "   ·   " + book.format, false) { model.chooseSource(book) }
            }
        }
        return
    }
    val records = model.sourceTerms
    var checked by remember(source.id) { mutableStateOf(setOf<String>()) }
    val chosen = records.filter { it.id in checked }
    val plan = remember(chosen, model.terms) { planInheritance(chosen, model.terms) }
    val conflicts = remember(records, model.terms, plan) {
        val existing = model.terms.flatMap { it.names() }.map { it.lowercase() }.toSet()
        val duplicate = records.filter { it.names().any { name -> name.lowercase() in existing } }
        (duplicate + plan.skipped).map { it.id }.toSet()
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(source.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { model.chooseSource(null) }) { Text("换一本") }
        TextButton(onClick = { checked = if (chosen.size == records.size) emptySet() else records.map { it.id }.toSet() }) {
            Text(if (records.isNotEmpty() && chosen.size == records.size) "清空" else "全选")
        }
    }
    if (records.isEmpty()) {
        HintText("这本书里还没有词条。")
        return
    }
    Column(Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
        LazyColumn(Modifier.weight(1f, fill = false)) {
            items(records, key = { it.id }) { term ->
                val selected = term.id in checked
                Row(Modifier.fillMaxWidth().clickable {
                    checked = if (selected) checked - term.id else checked + term.id
                }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(term.name, fontWeight = FontWeight.Medium)
                        if (term.aliases.isNotEmpty()) Text(term.aliases.joinToString(" · "),
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (term.id in conflicts) Text("冲突或超额", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        }
        HorizontalDivider()
        Text("将新增 " + plan.accepted.size + " 条，跳过 " + plan.skipped.size + " 条。说明和别名一起复制。",
            Modifier.padding(horizontal = 22.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp)
        QuietButton(onClick = { model.copyTerms(chosen) }, enabled = chosen.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 16.dp)) { Text("确认继承") }
    }
}
