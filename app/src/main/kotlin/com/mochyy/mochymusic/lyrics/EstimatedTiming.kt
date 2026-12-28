package com.mochyy.mochymusic.lyrics

/** For display only. Never write estimated timestamps to the lyric store. */
internal fun estimatedLines(lines: List<LyricsEntry>, durationMs: Long): List<LyricsEntry> {
    if (durationMs < 10000 || lines.size < 2) return lines
    val weights = lines.map { line ->
        val words = line.text.trim()
        val syllables = words.count { it.lowercaseChar() in "аеёиоуыэюяaeiouy" }
        when {
            words.isEmpty() -> 5
            words.startsWith("[") && words.endsWith("]") -> 4
            syllables > 0 -> (syllables * 3 + 12).coerceIn(16, 62)
            else -> words.length.coerceIn(8, 48) + 12
        }
    }
    val total = weights.sum().toLong()
    val intro = minOf(durationMs / 20, 8000L)
    var elapsed = 0L
    return lines.mapIndexed { i, line ->
        val start = intro + elapsed * (durationMs - 2 * intro) / total
        elapsed += weights[i]
        line.copy(time = start, words = null, syllables = null)
    }
}
