package com.mochyy.mochymusic.lyrics

internal data class LyricHit(val line: Int, val start: Int, val end: Int)

internal fun lyricHits(lines: List<String>, input: String): List<LyricHit> {
    val term = input.trim().replace('Ё', 'Е').replace('ё', 'е')
    if (term.isEmpty()) return emptyList()
    return buildList {
        lines.forEachIndexed { index, text ->
            val plain = text.replace('Ё', 'Е').replace('ё', 'е')
            var from = 0
            while (from < text.length) {
                val hit = plain.indexOf(term, from, ignoreCase = true)
                if (hit < 0) break
                add(LyricHit(index, hit, hit + term.length))
                from = hit + term.length
            }
        }
    }
}

internal fun nextLyricHit(index: Int, delta: Int, count: Int): Int =
    if (count < 1) 0 else Math.floorMod(index + delta, count)

internal fun lyricSeekPosition(startMs: Long, correctionMs: Int, timed: Boolean): Long? =
    if (timed) (startMs - correctionMs).coerceAtLeast(0L) else null

internal fun lyricPart(agent: String?, background: Boolean): String = when {
    background -> "Бэк-вокал"
    agent == "v1000" -> "Вместе"
    agent.isNullOrBlank() -> "Голос 1"
    agent.startsWith('v') && agent.drop(1).toIntOrNull() != null -> "Голос ${agent.drop(1)}"
    else -> agent
}
