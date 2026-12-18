package com.nore07.quietreader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ReadingModePicker(model: ReaderModel, inline: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val placement = if (inline) Modifier.width(258.dp).padding(horizontal = 6.dp)
        else Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
    Row(placement.background(colors.surfaceVariant, RoundedCornerShape(14.dp)).padding(3.dp)
        .selectableGroup()) {
        ReadingMode.entries.forEach { mode ->
            val selected = mode == model.readingMode
            val tint = if (selected) colors.actionInk else colors.onSurfaceVariant
            Row(Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                .background(if (selected) colors.actionFill else colors.surfaceVariant)
                .selectable(selected, role = Role.RadioButton, onClick = { model.chooseReadingMode(mode) })
                .heightIn(min = 40.dp), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(18.dp)) {
                    val w = size.width
                    val pen = 1.4.dp.toPx()
                    if (mode == ReadingMode.Curl) {
                        val page = Path().apply {
                            moveTo(w * .15f, w * .06f); lineTo(w * .85f, w * .06f)
                            lineTo(w * .85f, w * .6f); lineTo(w * .51f, w * .94f)
                            lineTo(w * .15f, w * .94f); close()
                            moveTo(w * .51f, w * .94f); lineTo(w * .51f, w * .6f)
                            lineTo(w * .85f, w * .6f)
                        }
                        drawPath(page, tint, style = Stroke(pen))
                    } else {
                        repeat(3) { i ->
                            val y = w * (.28f + i * .22f)
                            drawLine(tint, Offset(0f, y), Offset(w * .5f, y), pen)
                        }
                        drawLine(tint, Offset(w * .8f, w * .11f), Offset(w * .8f, w * .89f), pen)
                        for (sign in listOf(-1, 1)) {
                            val y = w * (.5f + .39f * sign)
                            for (side in listOf(-1, 1)) {
                                drawLine(tint, Offset(w * .8f, y), Offset(w * (.8f + .17f * side), y - .17f * sign * w), pen)
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(mode.label, color = tint, fontSize = 14.sp, maxLines = 1,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
            }
        }
    }
}
