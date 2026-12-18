package com.nore07.quietreader

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

enum class Paper(val display: String) { System("跟随系统"), White("纸白"), Warm("暖纸"), Night("夜读") }
enum class BookFont(val display: String, val family: String) {
    Sans("黑体", "sans-serif"), Serif("宋体", "serif"), Medium("中黑", "sans-serif-medium")
}

data class Appearance(
    val paper: Paper = Paper.System,
    val size: Int = 19,
    val font: BookFont = BookFont.Sans,
    val leading: Int = 150,
    val spacing: Int = 2,
    val paragraph: Int = 6,
    val margin: Int = 22
) {
    fun normalized() = copy(size = size.coerceIn(13, 34), leading = leading.coerceIn(105, 225),
        spacing = spacing.coerceIn(0, 18), paragraph = paragraph.coerceIn(0, 32), margin = margin.coerceIn(8, 48))

    fun write(prefs: SharedPreferences, prefix: String = "") {
        prefs.edit {
            putString(prefix + "paper", paper.name)
            putInt(prefix + "size", size)
            putString(prefix + "font", font.name)
            putInt(prefix + "leading", leading)
            putInt(prefix + "spacing", spacing)
            putInt(prefix + "paragraph", paragraph)
            putInt(prefix + "margin", margin)
        }
    }

    companion object {
        fun read(p: SharedPreferences, prefix: String = ""): Appearance {
            val defaults = Appearance()
            return Appearance(
                Paper.entries.find { it.name == p.getString(prefix + "paper", null) } ?: defaults.paper,
                p.getInt(prefix + "size", defaults.size),
                BookFont.entries.find { it.name == p.getString(prefix + "font", null) } ?: defaults.font,
                p.getInt(prefix + "leading", defaults.leading), p.getInt(prefix + "spacing", defaults.spacing),
                p.getInt(prefix + "paragraph", defaults.paragraph), p.getInt(prefix + "margin", defaults.margin)
            ).normalized()
        }
    }
}

private val paper = lightColorScheme(
    primary = Color(0xff2e5946), onPrimary = Color.White,
    primaryContainer = Color(0xffdae8dc), onPrimaryContainer = Color(0xff204936),
    background = Color(0xfff6f5ed), onBackground = Color(0xff203129),
    surface = Color(0xfffaf9f3), onSurface = Color(0xff203129),
    surfaceVariant = Color(0xffe9ede4), onSurfaceVariant = Color(0xff53665d),
    surfaceContainer = Color(0xffeff1e9), surfaceContainerHigh = Color(0xffeceee6),
    secondaryContainer = Color(0xffdce8db), onSecondaryContainer = Color(0xff1d4b38),
    outline = Color(0xff87968b), outlineVariant = Color(0xffd6dcd2)
)
private val warm = paper.copy(
    primary = Color(0xff7f5a34), onPrimaryContainer = Color(0xff5d3d23),
    primaryContainer = Color(0xffe4d2ae), background = Color(0xffefe4cd), onBackground = Color(0xff3e3125),
    surface = Color(0xfff6edd9), onSurface = Color(0xff3e3125),
    surfaceVariant = Color(0xffe7dbc2), onSurfaceVariant = Color(0xff69533a),
    surfaceContainer = Color(0xfff2e8d2), surfaceContainerHigh = Color(0xffe5d7bc),
    secondaryContainer = Color(0xffe4d2ae), onSecondaryContainer = Color(0xff523721),
    outline = Color(0xff938168), outlineVariant = Color(0xffd9c9a7)
)
internal val nightPalette = darkColorScheme(
    primary = Color(0xff8ba8c6), onPrimary = Color(0xff111f30),
    primaryContainer = Color(0xff202e3d), onPrimaryContainer = Color(0xffb9c9da),
    secondary = Color(0xff91a5ba), onSecondary = Color(0xff142231),
    secondaryContainer = Color(0xff2b425d), onSecondaryContainer = Color(0xffc4d4e6),
    tertiary = Color(0xff9da6be), onTertiary = Color(0xff181e2c),
    tertiaryContainer = Color(0xff303949), onTertiaryContainer = Color(0xffbec9dc),
    background = Color(0xff141414), onBackground = Color(0xffacafb4),
    surface = Color(0xff1b1b1b), onSurface = Color(0xffb8bec6),
    surfaceVariant = Color(0xff252525), onSurfaceVariant = Color(0xff92a1b0),
    surfaceDim = Color(0xff141414), surfaceBright = Color(0xff303030),
    surfaceContainerLowest = Color(0xff101010), surfaceContainerLow = Color(0xff191919),
    surfaceContainer = Color(0xff1f1f1f), surfaceContainerHigh = Color(0xff232323),
    surfaceContainerHighest = Color(0xff292929), surfaceTint = Color.Transparent,
    inverseSurface = Color(0xff29323d), inverseOnSurface = Color(0xffc1cad5),
    inversePrimary = Color(0xff93afd0),
    outline = Color(0xff697889), outlineVariant = Color(0xff3c444e)
)

internal val ColorScheme.isNight get() = background == nightPalette.background

// Keep blue for small details and text. Large filled actions should stay dark at night.
internal val ColorScheme.actionFill get() = if (isNight) secondaryContainer else primary
internal val ColorScheme.actionInk get() = if (isNight) onSecondaryContainer else onPrimary
internal val ColorScheme.trackFill get() = if (isNight) Color(0xff5d7b9f) else primary

@Composable
internal fun quietSliderColors() = with(MaterialTheme.colorScheme) {
    if (isNight) SliderDefaults.colors(activeTrackColor = trackFill, inactiveTrackColor = primaryContainer)
    else SliderDefaults.colors()
}

@Composable
internal fun QuietButton(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Button(onClick, modifier, enabled, colors = ButtonDefaults.buttonColors(
        containerColor = colors.actionFill, contentColor = colors.actionInk
    ), content = content)
}

@Composable
fun QuietTheme(choice: Paper, content: @Composable (Boolean) -> Unit) {
    val scheme = when (choice) {
        Paper.System -> if (isSystemInDarkTheme()) nightPalette else paper
        Paper.White -> paper
        Paper.Warm -> warm
        Paper.Night -> nightPalette
    }
    MaterialTheme(colorScheme = scheme) { content(scheme === nightPalette) }
}
