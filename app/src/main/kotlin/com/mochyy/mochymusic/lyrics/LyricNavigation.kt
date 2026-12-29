package com.mochyy.mochymusic.lyrics

internal data class LyricHit(val line: Int, val start: Int, val end: Int)

internal fun lyricHits(lines: List<String>, input: String): List<LyricHit> {
    val term = input.trim().replace('Ё', 'Е').replace('ё', 'е')
    if (term.isEmpty()) return emptyList()
    val spaces = Regex("[\\s\\u00a0]+")
    val pattern = Regex(term.split(spaces).joinToString(spaces.pattern) { Regex.escape(it) }, RegexOption.IGNORE_CASE)
    return buildList {
        lines.forEachIndexed { index, text ->
            pattern.findAll(text.replace('Ё', 'Е').replace('ё', 'е')).forEach {
                add(LyricHit(index, it.range.first, it.range.last + 1))
            }
        }
    }
}

internal fun nextLyricHit(index: Int, delta: Int, count: Int): Int =
    if (count < 1) 0 else Math.floorMod(index + delta, count)

internal fun lyricSeekPosition(startMs: Long, correctionMs: Int, timed: Boolean, durationMs: Long = 0): Long? {
    if (!timed || startMs < 0) return null
    return (startMs - correctionMs).coerceIn(0L, durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
}

internal fun manualOffset(ms: Int) = kotlin.math.round(ms.coerceIn(-5000, 5000) / 100.0).toInt() * 100

internal fun lyricPart(agent: String?, background: Boolean): String {
    val name = agent.orEmpty().trim()
    val voice = name.takeIf { it.startsWith("v", true) }?.drop(1)?.toIntOrNull()
    return when {
        background && name.isNotEmpty() && voice == null -> "Бэк-вокал · $name"
        background -> "Бэк-вокал"
        voice == 1000 -> "Вместе"
        voice != null -> "Голос $voice"
        else -> name.ifBlank { "Голос 1" }
    }
}
