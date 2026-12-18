package com.nore07.quietreader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

@Composable
fun BackupActions(model: ReaderModel) {
    val write = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) model.exportRecords(uri)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.previewRecords(uri)
    }
    Text("阅读记录", fontWeight = FontWeight.SemiBold)
    Text("保存进度、书签、笔记、词条和排版。文件未加密，不含原书。请保存在可信位置。",
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton(onClick = { write.launch("静读记录-" + LocalDate.now() + ".json") }, Modifier.weight(1f)) {
            Text("导出备份")
        }
        OutlinedButton(onClick = { open.launch(arrayOf("*/*")) }, Modifier.weight(1f)) { Text("恢复备份") }
    }
    HorizontalDivider(Modifier.padding(vertical = 16.dp))
}

@Composable
fun RestorePanel(model: ReaderModel, preview: BackupPreview) {
    var style by rememberSaveable { mutableStateOf(preview.matches > 0) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    PanelTitle("恢复前核对", model)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = 22.dp, end = 22.dp, bottom = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                Text("匹配 " + preview.matches + " 本，跳过 " + preview.unmatched + " 本", fontWeight = FontWeight.SemiBold)
                Text(preview.bookmarks.toString() + " 条书签    " + preview.terms + " 个词条", fontSize = 14.sp)
            }
        }
        if (preview.matches > 0) {
            Text("将替换匹配书籍的进度、书签、笔记、词条和别名，并清空这些书的跳转历史。保留手机上的书名和分类。")
            if (preview.withLocalNotes > 0) Text("其中 " + preview.withLocalNotes + " 本已有本地标注。建议先导出当前记录。",
                color = MaterialTheme.colorScheme.error)
        }
        if (preview.unmatched > 0 || preview.matches == 0) {
            Text("请先把相同版本的原书导入书架。只匹配文件内容，同名的不同版本会跳过。",
                fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().clickable { style = !style }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(style, onCheckedChange = { style = it })
            Text("恢复排版与主题（" + preview.appearance.paper.display + "）")
        }
        QuietButton(onClick = { confirm = true }, enabled = preview.matches > 0 || style, modifier = Modifier.fillMaxWidth()) {
            Text(if (preview.matches == 0) "仅恢复排版与主题" else "恢复匹配的阅读记录")
        }
    }
    if (confirm) ConfirmAction("确认恢复？",
        if (preview.matches == 0) "将覆盖当前排版与主题，不改动书架记录。"
        else "将用备份替换 " + preview.matches + " 本书的记录。未匹配的书保留原状。",
        "确认恢复", { confirm = false }) {
        confirm = false
        model.confirmRestore(style)
    }
}
