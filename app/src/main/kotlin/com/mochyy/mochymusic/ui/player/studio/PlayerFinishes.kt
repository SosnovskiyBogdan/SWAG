package com.mochyy.mochymusic.ui.player.studio

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

internal data class PlayerFinish(val title: String, val base: Color, val accent: Color)
internal val finishes = listOf(
    PlayerFinish("Оригинал", Color.Transparent, Color.Transparent),
    PlayerFinish("Обсидиан", Color(0xFF100F14), Color(0xFFFFBCA8)),
    PlayerFinish("Орех", Color(0xFF30160F), Color(0xFFFFB552)),
    PlayerFinish("Титан", Color(0xFF172437), Color(0xFFA1DEFF)),
    PlayerFinish("Сияние", Color(0xFF211336), Color(0xFF68FFE0)),
)
internal val LocalFinish = compositionLocalOf { 0 }

// Paint behind the controls. Styles with their own opaque surfaces get only edge lighting.
internal fun Modifier.finishLight(row: Int, deck: Boolean = false, reveal: () -> Float = { 1f }): Modifier {
    if (row !in 1..finishes.lastIndex) return this
    val finish = finishes[row]
    return drawWithCache {
        val w = size.width
        val h = size.height
        val highlight = when (row) {
            1 -> Brush.radialGradient(listOf(finish.accent, Color.Transparent), Offset(w * .93f, h * .19f), w * .72f + 1f)
            2 -> Brush.linearGradient(listOf(finish.accent, Color.Transparent, finish.accent), Offset.Zero, Offset(w + 1f,h))
            3 -> Brush.linearGradient(listOf(finish.accent, Color.Transparent, finish.accent, Color.Transparent), Offset.Zero, Offset(w + 1f,h * .45f))
            else -> Brush.linearGradient(listOf(Color(0xFFAA59FF), Color.Transparent, finish.accent), Offset(w,0f), Offset(0f,h + 1f))
        }
        val shade = Brush.verticalGradient(listOf(finish.base, Color.Transparent, finish.base))
        val grain = if (deck && row == 2) List(48) { i ->
            androidx.compose.ui.graphics.Path().apply {
                val x = (i + .5f) * w / 48
                moveTo(x,0f)
                cubicTo(x + w * .12f,h * .27f,x - w * .09f,h * .55f,x,h)
            }
        } else emptyList()
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
        onDrawWithContent {
            drawContent()
            val a = reveal().coerceIn(0f,1f)
            if (a > 0f) {
                if (deck) drawRect(finish.base, alpha = a * .88f)
                drawRect(shade, alpha = a * if (deck) .65f else .24f)
                drawRect(highlight, alpha = a * if (deck) .32f else .20f)
                grain.forEach { drawPath(it, finish.accent, alpha = a * .065f, style = stroke) }
            }
        }
    }
}
