package com.nore07.quietreader

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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

    fun write(prefs: SharedPreferences) {
        prefs.edit {
            putString("paper", paper.name)
            putInt("size", size)
            putString("font", font.name)
            putInt("leading", leading)
            putInt("spacing", spacing)
            putInt("paragraph", paragraph)
            putInt("margin", margin)
        }
    }

    companion object {
        fun read(p: SharedPreferences): Appearance {
            val defaults = Appearance()
            return Appearance(
                Paper.entries.find { it.name == p.getString("paper", null) } ?: defaults.paper,
                p.getInt("size", defaults.size),
                BookFont.entries.find { it.name == p.getString("font", null) } ?: defaults.font,
                p.getInt("leading", defaults.leading), p.getInt("spacing", defaults.spacing),
                p.getInt("paragraph", defaults.paragraph), p.getInt("margin", defaults.margin)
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
    primary = Color(0xffb2d9bd), onPrimary = Color(0xff153926),
    primaryContainer = Color(0xff333333), onPrimaryContainer = Color(0xffe0e0dc),
    background = Color(0xff202020), onBackground = Color(0xffdfdfdc),
    surface = Color(0xff282828), onSurface = Color(0xffe5e5e2),
    surfaceVariant = Color(0xff393939), onSurfaceVariant = Color(0xffbdbdbd),
    surfaceDim = Color(0xff202020), surfaceBright = Color(0xff404040),
    surfaceContainerLowest = Color(0xff1b1b1b), surfaceContainerLow = Color(0xff242424),
    surfaceContainer = Color(0xff2c2c2c), surfaceContainerHigh = Color(0xff323232),
    surfaceContainerHighest = Color(0xff393939), surfaceTint = Color.Transparent,
    secondaryContainer = Color(0xff314d3b), onSecondaryContainer = Color(0xffc0e4c9),
    outline = Color(0xff959595), outlineVariant = Color(0xff484848)
)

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
