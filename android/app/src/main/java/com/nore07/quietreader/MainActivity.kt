package com.nore07.quietreader

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    val model: ReaderModel by viewModels()
    // Use this activity's application, not the first application cached by a process-wide factory.
    val scan: ScanModel by viewModels { AndroidViewModelFactory(application) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            QuietTheme(model.appearance.paper) { dark ->
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                ReadingBrightness(window, model)
                QuietReader(model, scan)
            }
        }
    }

    private val heldVolume = mutableSetOf<Int>()

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            if (event.repeatCount > 0 && keyCode in heldVolume) return true
            val turn = model.volumeTurn
            if (event.repeatCount == 0 && turn != null && model.active != null && model.immersion.volume &&
                !model.menu && model.panel == null && !model.working && hasWindowFocus()) {
                heldVolume.add(keyCode)
                turn(if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) 1 else -1)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        heldVolume.remove(keyCode) || super.onKeyUp(keyCode, event)

    override fun onStop() {
        heldVolume.clear()
        model.save()
        super.onStop()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietReader(model: ReaderModel, scan: ScanModel) {
    // Room may signal an invalidation while the reader swaps leaves. Publish it on the UI thread.
    val books by model.shelf.collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main.immediate)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) model.importUri(it)
    }
    val notices = remember { SnackbarHostState() }
    LaunchedEffect(model) {
        model.notices.collectLatest { notice ->
            val result = notices.showSnackbar(notice.message, notice.action,
                duration = if (notice.action == null) SnackbarDuration.Short else SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) notice.run?.invoke()
        }
    }
    val loaded = model.active
    val shelfState = rememberSaveableStateHolder()
    var lifting by remember { mutableStateOf<LiftedBook?>(null) }
    var lastRead by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(loaded, model.working) {
        if (loaded != null) lastRead = loaded.book.id
        if (loaded == null && !model.working) lifting = null
    }
    LaunchedEffect(loaded?.book?.id, model.canUndoAlias) {
        if (!model.canUndoAlias && notices.currentSnackbarData?.visuals?.actionLabel == "撤销") {
            notices.currentSnackbarData?.dismiss()
        }
    }
    BackHandler(enabled = loaded != null || model.panel != null) {
        when {
            model.panel != null -> model.dismiss()
            model.menu -> model.menu = false
            model.search.hit != null -> model.stopSearch()
            else -> model.closeBook()
        }
    }
    // Paper may extend behind the system bars. Interactive content stays inside the safe area.
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (loaded != null) key(loaded.book.id, loaded.book.encoding) { ReadingScreen(model, loaded) }
    }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (loaded == null && scan.stage != null) {
            ScanScreen(scan)
        } else if (loaded == null) {
            shelfState.SaveableStateProvider("shelf") {
                ShelfScreen(model, books, lastRead, scan::show, add = { picker.launch(arrayOf("*/*")) }) { volume ->
                    if (!model.working) {
                        lifting = volume
                        model.open(volume.book.id)
                    }
                }
            }
            LaunchedEffect(Unit) { lastRead = null }
        } else key(loaded.book.id, loaded.book.encoding) {
            lifting?.takeIf { it.book.id == loaded.book.id }?.let { volume ->
                OpenVolume(volume) { lifting = null }
            }
        }
        if (model.working && model.panel == null) {
            Surface(modifier = Modifier.align(Alignment.Center), shape = RoundedCornerShape(22.dp),
                shadowElevation = 6.dp) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(model.operationLabel)
                }
            }
        }
        val bottom = when {
            loaded == null -> 12.dp
            model.menu -> 204.dp
            model.search.hit != null -> 90.dp
            else -> 44.dp
        }
        SnackbarHost(notices, Modifier.align(Alignment.BottomCenter)
            .padding(start = 12.dp, end = 12.dp, bottom = bottom))
    }
    val panel = model.panel
    if (panel != null) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { if (!model.working) model.dismiss() }, sheetState = sheet,
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom) }
        ) {
            ReadingBrightness((LocalView.current.parent as? DialogWindowProvider)?.window, model)
            if (model.panelHint.isNotBlank()) {
                Text(model.panelHint, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp))
            }
            if (model.working) {
                Row(Modifier.fillMaxWidth().padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(model.operationLabel)
                }
            } else PanelContent(panel, model, loaded)
        }
    }
}
