package com.nore07.quietreader

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ScanScreen(scan: ScanModel) {
    val stage = scan.stage ?: return
    var discard by remember { mutableStateOf(false) }
    val back = {
        when (stage) {
            ScanStage.Setup -> scan.leave(true)
            ScanStage.Searching, ScanStage.Importing -> scan.stop()
            ScanStage.Results -> if (scan.selected.isEmpty()) scan.leave(false) else discard = true
            ScanStage.Summary -> scan.review()
        }
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            val previous = when (stage) {
                ScanStage.Searching -> "停止扫描"
                ScanStage.Importing -> "停止加入"
                ScanStage.Results -> "返回扫描设置"
                ScanStage.Summary -> "返回结果"
                else -> "返回书架"
            }
            IconButton(onClick = back, enabled = !scan.stopping) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, previous, tint = MaterialTheme.colorScheme.primary)
            }
            val heading = when (stage) {
                ScanStage.Setup, ScanStage.Searching -> "扫描找书"
                ScanStage.Results -> if (scan.report.files.isEmpty() && scan.report.hidden > 0) "扫描结果"
                    else "找到 " + scan.report.files.size + " 个文件"
                ScanStage.Importing -> "加入书架"
                ScanStage.Summary -> "入架结果"
            }
            Text(heading, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (stage == ScanStage.Results) TextButton(onClick = back) { Text("重新扫描") }
        }
        when (stage) {
            ScanStage.Setup -> ScanSetup(scan)
            ScanStage.Searching, ScanStage.Importing -> ScanRunning(scan, stage == ScanStage.Searching)
            ScanStage.Results -> ScanResults(scan)
            ScanStage.Summary -> ScanSummary(scan)
        }
    }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false }, title = { Text("返回扫描设置？") },
        text = { Text("将取消已选的 " + scan.selected.size + " 个文件。已加入书架的书会保留。") },
        confirmButton = { TextButton(onClick = { discard = false; scan.leave(false) }) { Text("放弃选择") } },
        dismissButton = { TextButton(onClick = { discard = false }) { Text("继续挑选") } }
    )
}

@Composable
private fun ScanSetup(scan: ScanModel) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var explain by remember { mutableStateOf(false) }
    var forget by remember { mutableStateOf<FolderGrant?>(null) }
    var autoStart by rememberSaveable { mutableStateOf(false) }
    val quickPick = !scan.shared && scan.folders.isEmpty()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) scan.addFolder(uri, autoStart)
        autoStart = false
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { scan.start() }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { scan.start() }
    fun pick(startImmediately: Boolean) {
        autoStart = startImmediately
        scan.message = ""
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try { picker.launch(intent) }
        catch (_: ActivityNotFoundException) { scan.message = "此设备没有可用的系统文件选择器" }
        catch (_: SecurityException) { scan.message = "无法打开文件夹，请检查系统文件选择器" }
    }
    fun requestShared() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            legacy.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            return
        }
        val appPage = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.fromParts("package", context.packageName, null))
        try { settings.launch(appPage) }
        catch (_: RuntimeException) {
            try { settings.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            catch (_: RuntimeException) { scan.message = "设备未提供此权限入口，请改用指定文件夹" }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp)) {
            ScanHeading("查找格式")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(null, *ScanFormat.entries.toTypedArray()).forEach { format ->
                    val active = if (scan.formats == ScanFormat.all) format == null else format in scan.formats
                    ScanChip(format?.name ?: "全部可读", active) { scan.toggleFormat(format) }
                }
            }
            ScanNote("可多选。全部可读包含 EPUB、TXT 和 PDF。")
            Spacer(Modifier.height(26.dp))
            ScanHeading("查找范围")
            if (scan.supportsShared) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanChip("指定文件夹", !scan.shared) { scan.chooseScope(false) }
                    ScanChip("手机共享存储", scan.shared) { scan.chooseScope(true) }
                }
            }
            if (scan.shared) {
                ScanNote("遍历本机和存储卡可访问的共享目录，包括下载和聊天应用保存的文件。跳过隐藏目录及受系统保护的应用数据。")
                Spacer(Modifier.height(12.dp))
                ScanNote(if (Build.VERSION.SDK_INT >= 30) "需要在系统中允许「管理所有文件」。可随时在设置中关闭。"
                    else "开始扫描时需要允许读取存储空间。")
            } else {
                ScanNote("自动查找勾选的文件夹及子目录。可添加多个位置，系统允许时会记住授权。")
                Spacer(Modifier.height(12.dp))
                scan.folders.forEach { folder ->
                    val checked = folder.uri in scan.enabledFolders
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .background(colors.surfaceVariant, RoundedCornerShape(14.dp)),
                        verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).toggleable(checked, enabled = !scan.loading, role = Role.Checkbox) {
                            scan.toggleFolder(folder.uri)
                        }.padding(vertical = 12.dp, horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, null)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(folder.directory.folder, color = colors.onSurface)
                                if (!folder.saved) ScanNote("仅本次可用")
                            }
                        }
                        IconButton(onClick = { forget = folder }, enabled = !scan.loading) {
                            Icon(Icons.Default.Close, "移除 " + folder.directory.folder, tint = colors.onSurfaceVariant)
                        }
                    }
                }
                OutlinedButton(onClick = { pick(false) }, enabled = !scan.loading,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp).heightIn(min = 48.dp)) {
                    Icon(Icons.Default.Add, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加文件夹")
                }
                if (Build.VERSION.SDK_INT >= 30) ScanNote("如果「下载」不能直接选择，可选它的子文件夹。")
            }
            Spacer(Modifier.height(18.dp))
            Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceVariant) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    ScanOption("隐藏已入架的书", scan.hideShelved, scan::enableShelfFilter)
                    ScanNote(if (scan.hideShelved) "在本机读取可能重复的文件来核对内容。改名的副本也会隐藏。"
                        else "保留已入架文件，确认加入时仍会去重。")
                    HorizontalDivider(Modifier.padding(top = 12.dp, bottom = 4.dp), color = colors.outlineVariant)
                    ScanOption("显示封面", scan.showCovers, scan::enableCovers)
                    ScanNote(when {
                        scan.showCovers -> "仅为可见结果读取 EPUB 封面、PDF 首页或 TXT 同名图片。确认后才加入书架。"
                        scan.hideShelved -> "不加载封面，只在核对重复或确认入架时打开文件。"
                        else -> "只查看文件名、格式、大小和目录等信息。确认入架后才打开所选文件。"
                    })
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
            if (scan.message.isNotBlank()) Text(scan.message, color = colors.primary,
                modifier = Modifier.padding(bottom = 8.dp))
            QuietButton(onClick = {
                when {
                    quickPick -> pick(true)
                    scan.needsPermission() -> explain = true
                    else -> scan.start()
                }
            }, enabled = !scan.loading, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Text(when {
                    scan.loading -> "正在读取文件夹…"
                    quickPick -> "选择文件夹并扫描"
                    else -> "开始扫描"
                }, fontSize = 16.sp)
            }
        }
    }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("允许扫描共享存储？") },
        text = { Text(if (Build.VERSION.SDK_INT >= 30)
            "系统的「管理所有文件」包含共享文件的读写权限。静读只读取原件，扫描结果留在本机。开启后返回这里会自动扫描。也可以只选书籍文件夹。"
            else "需要读取共享存储来查找书籍。授权后会自动扫描，也可以只选书籍文件夹。") },
        confirmButton = { TextButton(onClick = { explain = false; requestShared() }) {
            Text(if (Build.VERSION.SDK_INT >= 30) "去系统设置" else "申请读取")
        } },
        dismissButton = { TextButton(onClick = { explain = false; scan.chooseScope(false) }) { Text("只选文件夹") } }
    )
    forget?.let { folder ->
        AlertDialog(onDismissRequest = { forget = null }, title = { Text("移除扫描位置？") },
            text = { Text("移除「" + folder.directory.folder + "」并释放已保存的文件夹授权。原文件和书架都不会改变。") },
            confirmButton = { TextButton(onClick = { scan.removeFolder(folder); forget = null }) { Text("移除") } },
            dismissButton = { TextButton(onClick = { forget = null }) { Text("取消") } })
    }
}

@Composable
private fun ScanOption(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(
            checkedTrackColor = colors.actionFill, checkedThumbColor = colors.actionInk))
    }
}

@Composable
private fun ScanHeading(title: String) {
    Text(title, Modifier.padding(bottom = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground)
}

@Composable
fun ScanChip(label: String, active: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = 48.dp).selectable(active, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(12.dp)
        Text(label, Modifier.clip(shape).background(if (active) colors.actionFill else colors.surface)
            .border(1.dp, if (active) colors.primary.copy(alpha = if (colors.isNight) .55f else 1f)
                else colors.onSurfaceVariant.copy(alpha = .3f), shape)
            .padding(horizontal = 13.dp, vertical = 9.dp), fontSize = 14.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) colors.actionInk else colors.onSurface)
    }
}

@Composable
private fun ScanRunning(scan: ScanModel, searching: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val progress = scan.progress
        val comparing = searching && progress.candidates > 0
        if (searching && !comparing) CircularProgressIndicator() else LinearProgressIndicator(
            progress = {
                if (comparing) progress.checked.toFloat() / progress.candidates
                else scan.importing.toFloat() / scan.total.coerceAtLeast(1)
            }, color = colors.trackFill, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(24.dp))
        Text(when {
            comparing -> "正在核对书架 " + progress.checked + " / " + progress.candidates
            searching -> "已找到 " + progress.matches + " 个文件"
            else -> "已处理 " + scan.importing + " / " + scan.total
        }, color = colors.onBackground, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        ScanNote(when {
            comparing -> "只隐藏内容一致的文件，停止后保留未核对的文件。"
            searching -> "已检查 " + progress.directories + " 个文件夹，停止后可查看已有结果"
            else -> "停止后将完成当前这一本，已加入的书会保留"
        })
        Spacer(Modifier.height(18.dp))
        OutlinedButton(onClick = scan::stop, enabled = !scan.stopping) {
            Text(if (scan.stopping) "正在停止…" else if (searching) "停止并查看" else "停止加入")
        }
    }
}

@Composable
private fun ScanSummary(scan: ScanModel) {
    val result = scan.batch
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Surface(shape = RoundedCornerShape(20.dp), color = colors.primaryContainer,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp)) {
                        Text("已加入 " + result.added + " 本", fontWeight = FontWeight.Bold, fontSize = 23.sp)
                        Spacer(Modifier.height(8.dp))
                        Text("已在书架 " + result.duplicates + " 本  ·  失败 " + result.failures.size + " 个")
                        if (result.missingCovers > 0) Text("有 " + result.missingCovers + " 张封面未能保存，书籍仍可阅读。")
                        if (result.remaining > 0) Text("已停止，还有 " + result.remaining + " 个未处理")
                    }
                }
            }
            if (scan.selected.isNotEmpty()) item { ScanNote("没能加入的文件仍然勾选，可返回结果重新挑选。") }
            items(result.failures) { failure ->
                Column {
                    Text(failure.file.name, color = colors.onBackground, fontWeight = FontWeight.Medium)
                    ScanNote(failure.file.folder)
                    ScanNote(failure.reason)
                }
            }
        }
        TextButton(onClick = scan::review, modifier = Modifier.fillMaxWidth()) { Text("继续挑选") }
        QuietButton(onClick = { scan.leave(true) }, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            .heightIn(min = 50.dp)) { Text("返回书架") }
    }
}
@Composable
fun ScanNote(text: String) {
    Text(text, fontSize = 14.sp, lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
