package com.nore07.quietreader

import android.content.SharedPreferences
import android.view.HapticFeedbackConstants
import android.view.Window
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import kotlin.math.roundToInt

internal enum class Hand(val label: String) { Both("双手"), Left("左手"), Right("右手") }

internal data class Immersion(
    val hand: Hand = Hand.Both,
    val volume: Boolean = false,
    val feedback: Boolean = false,
    val corners: Boolean = true,
    val day: Int = 55,
    val night: Int = 15,
    val systemDay: Boolean = true,
    val systemNight: Boolean = true
) {
    fun system(dark: Boolean) = if (dark) systemNight else systemDay
    fun level(dark: Boolean) = if (dark) night else day
    fun brightness(dark: Boolean) = if (system(dark)) -1f else level(dark) / 100f

    fun save(p: SharedPreferences) = p.edit {
        putString("hand", hand.name)
        putBoolean("volume", volume)
        putBoolean("feedback", feedback)
        putBoolean("corners", corners)
        putInt("dayBrightness", day)
        putInt("nightBrightness", night)
        putBoolean("systemDay", systemDay)
        putBoolean("systemNight", systemNight)
    }

    companion object {
        fun read(p: SharedPreferences) = Immersion(
            Hand.entries.find { it.name == p.getString("hand", null) } ?: Hand.Both,
            p.getBoolean("volume", false), p.getBoolean("feedback", false), p.getBoolean("corners", true),
            p.getInt("dayBrightness", 55).coerceIn(3, 100), p.getInt("nightBrightness", 15).coerceIn(3, 100),
            p.getBoolean("systemDay", true), p.getBoolean("systemNight", true)
        )
    }
}

internal fun Hand.direction(x: Float, y: Float): Int = when (this) {
    Hand.Both -> when { x < .3f -> -1; x > .7f -> 1; else -> 0 }
    Hand.Left, Hand.Right -> when {
        (if (this == Hand.Left) x else 1f - x) > .40f -> 0
        y < .4f -> -1
        else -> 1
    }
}

internal fun ReaderModel.tapArea(x: Float, y: Float, turn: (Int) -> Unit) {
    when (val step = immersion.hand.direction(x, y)) {
        0 -> menu = true
        else -> turn(step)
    }
}

@Composable
internal fun ReadingBrightness(window: Window?, model: ReaderModel) {
    if (window == null) return
    val level = if (model.active == null) -1f else model.immersion.brightness(MaterialTheme.colorScheme.isNight)
    SideEffect {
        val attributes = window.attributes
        if (attributes.screenBrightness != level) {
            attributes.screenBrightness = level
            window.attributes = attributes
        }
    }
}

@Composable
internal fun pageFeedback(model: ReaderModel): () -> Unit {
    val view = LocalView.current
    return {
        if (model.immersion.feedback && view.hasWindowFocus()) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
}

// Registered only by the visible reader, never by the adjacent sheet in the animation.
@Composable
internal fun VolumePaging(model: ReaderModel, enabled: Boolean, turn: (Int) -> Unit) {
    if (!enabled || !model.immersion.volume) return
    val latest by rememberUpdatedState(turn)
    DisposableEffect(model) {
        val handler: (Int) -> Unit = { latest(it) }
        model.volumeTurn = handler
        onDispose { if (model.volumeTurn === handler) model.volumeTurn = null }
    }
}

@Composable
private fun Option(title: String, on: Boolean, hint: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change)
        .heightIn(min = 52.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, fontSize = 16.sp)
            if (hint != null) Text(hint, fontSize = 13.sp, lineHeight = 19.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
internal fun ImmersionPanel(model: ReaderModel) {
    val prefs = model.immersion
    val dark = MaterialTheme.colorScheme.isNight
    val pdf = model.active?.doc?.pdf == true
    PanelTitle("沉浸阅读", model)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(start = 22.dp, end = 22.dp, bottom = 26.dp)) {
        Option("这本书单独设置", model.individual,
            if (pdf) "单独记住翻页方式，关闭后跟随通用设置"
            else "单独记住翻页方式和排版，主题仍通用") { model.setIndividual(it) }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Option("跟随系统亮度", prefs.system(dark),
            if (dark) "夜读 · 仅在书中生效" else "日间 · 仅在书中生效") {
            model.configure(if (dark) prefs.copy(systemNight = it) else prefs.copy(systemDay = it))
        }
        if (!prefs.system(dark)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(prefs.level(dark).toFloat(), { v ->
                    val n = v.roundToInt()
                    model.configure(if (dark) prefs.copy(night = n) else prefs.copy(day = n))
                }, valueRange = 3f..100f, colors = quietSliderColors(),
                    modifier = Modifier.weight(1f).semantics { contentDescription = "阅读亮度" })
                Text("${prefs.level(dark)}%", Modifier.padding(start = 12.dp), fontSize = 14.sp)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("轻点翻页", fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Hand.entries.forEach { hand ->
                FilterChip(prefs.hand == hand, { model.configure(prefs.copy(hand = hand)) },
                    label = { Text(hand.label) })
            }
        }
        val side = if (prefs.hand == Hand.Left) "左" else "右"
        Text(if (prefs.hand == Hand.Both) "左侧上一页，右侧下一页，轻点中间打开菜单"
            else "${side}侧上方返回上一页，下方翻到下一页，其余区域打开菜单",
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, lineHeight = 19.sp)
        Spacer(Modifier.height(8.dp))
        Option("音量键翻页", prefs.volume, "音量减翻到下一页，音量加返回上一页") {
            model.configure(prefs.copy(volume = it))
        }
        Option("翻页触感", prefs.feedback, "翻页完成时轻振，遵循系统触感设置") {
            model.configure(prefs.copy(feedback = it))
        }
        Option("显示折角", prefs.corners, "轻点或下拉左上角添加书签，再点可写笔记") {
            model.configure(prefs.copy(corners = it))
        }
    }
}
