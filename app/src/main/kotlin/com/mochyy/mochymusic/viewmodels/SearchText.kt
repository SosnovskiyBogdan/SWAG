package com.mochyy.mochymusic.viewmodels

internal fun String.searchKey() = trim().lowercase().replace('ё', 'е')

internal fun String.searchRank(key: String): Int {
    if (this == key) return 0
    if (startsWith(key)) return 1
    if (contains(key)) return 2
    if (key.length !in 4..48 || kotlin.math.abs(length - key.length) > 1) return 4
    val short = if (length <= key.length) this else key
    val long = if (length <= key.length) key else this
    val first = short.indices.firstOrNull { short[it] != long[it] } ?: return 3
    if (short.length == long.length && first + 1 < length &&
        short[first] == long[first+1] && short[first+1] == long[first] &&
        short.regionMatches(first+2, long, first+2, length-first-2)) return 3
    val offset = if (short.length == long.length) first+1 else first
    return if (short.regionMatches(offset, long, first+1, short.length-offset)) 3 else 4
}

private const val latinBoard = "`qwertyuiop[]asdfghjkl;'zxcvbnm,."
private const val russianBoard = "ёйцукенгшщзхъфывапролджэячсмитьбю"
private val letters = "абвгдежзийклмнопрстуфхцчшщъыьэюя".toList().zip(
    listOf("a","b","v","g","d","e","zh","z","i","y","k","l","m","n","o","p","r","s","t","u","f","h","ts","ch","sh","shch","","y","","e","yu","ya")
).toMap()
internal fun String.foldMusic() = buildString {
    for (c in this@foldMusic.searchKey()) if (c.isLetterOrDigit()) append(letters[c] ?: c.toString())
}
internal fun String.correctBoard(): String {
    val key = searchKey()
    if (key.length !in 3..64 || key.none { it.isLetter() }) return key
    val ru = key.any { it in 'а'..'я' }
    val from = if (ru) russianBoard else latinBoard
    val to = if (ru) latinBoard else russianBoard
    return buildString { key.forEach { append(to.getOrNull(from.indexOf(it)) ?: it) } }
}
internal class MusicNeedle(text: String) {
    val key = text.searchKey()
    private val fold = key.foldMusic()
    private val switched = key.correctBoard()
    fun rank(name: String, normalized: String): Int {
        val direct = name.searchRank(key)
        if (direct < 3) return direct
        if (fold.length >= 2 && normalized == fold) return 1
        if (switched != key && name == switched) return 1
        if (fold.length >= 3 && normalized.contains(fold)) return 2
        if (switched != key && name.startsWith(switched)) return 2
        return direct
    }
}

/** Additional queries only for a weak result. Never replace the user's original input. */
internal fun String.artistAlternatives(): List<String> {
    val key = searchKey()
    if (key.length !in 3..40) return emptyList()
    val result = linkedSetOf<String>()
    if (key.all { it in 'a'..'z' || it == ' ' }) {
        val reverse = letters.entries.filter { it.value.isNotEmpty() }.sortedByDescending { it.value.length }
        result += buildString {
            var i = 0
            while (i < key.length) {
                val token = reverse.firstOrNull { key.startsWith(it.value, i) }
                if (token == null) append(key[i++]) else {
                    append(if (token.value == "e" && (i == 0 || key[i-1] == ' ')) 'э' else token.key)
                    i += token.value.length
                }
            }
        }
    }
    if (key.matches(Regex("[0-9]+ [0-9]+"))) result += key.replace(' ', '/')
    if (key.any { it in 'а'..'я' }) result += key.foldMusic()
    result += key.correctBoard()
    result += key.replace(Regex("""(.)\1+"""), "$1")
    return result.filter { it.isNotBlank() && it != key }.take(3)
}

/** Suggestions are opt-in. Do not look up handles, links or mixed-script artist names. */
internal fun layoutSuggestion(input: String): String? {
    val raw = input.trim()
    if (raw.length !in 3..64 || raw.none(Char::isLetter) || raw.contains("://") ||
        raw.startsWith("www.", ignoreCase = true) || '@' in raw) return null
    val key = raw.lowercase()
    if (Regex("""[a-z0-9.-]+\.[a-z]{2,}""").matches(key)) return null
    if (key.any { it !in latinBoard && !it.isDigit() && it != ' ' }) return null
    return key.correctBoard().takeIf { it != key }
}


internal class SearchCredit(val id: String, title: String, artist: String) {
    val title = title.searchKey()
    val artist = artist.searchKey()
    val titleKey = title.foldMusic()
    val artistKey = artist.foldMusic()
}

/** Stable order inside each rank. Only retain enough ids to fill the preview. */
internal fun List<SearchCredit>.previewIds(query: String, limit: Int): List<String> {
    val needle = MusicNeedle(query)
    val grouped = Array(4) { mutableListOf<String>() }
    for (row in this) {
        val rank = minOf(needle.rank(row.title, row.titleKey), needle.rank(row.artist, row.artistKey))
        if (rank < grouped.size && grouped[rank].size < limit) grouped[rank].add(row.id)
        if (grouped[0].size == limit) break
    }
    return grouped.flatMap { it }.take(limit)
}

internal fun artistExamples(credits: List<Pair<String, String>>): Map<String, String> {
    val valid = credits.filter { it.first.isNotBlank() && it.second.isNotBlank() }.distinct()
    val owners = valid.groupingBy { it.second.searchKey() }.eachCount()
    val used = mutableSetOf<String>()
    return valid.groupBy({ it.first }, { it.second }).entries.sortedBy { it.value.size }.associate { (id, titles) ->
        val title = titles.firstOrNull { owners[it.searchKey()] == 1 }
            ?: titles.firstOrNull { it.searchKey() !in used } ?: titles.first()
        used += title.searchKey()
        id to title
    }
}

internal fun playlistTerms(input: String) = input.searchKey().split(Regex("[\\s\\u00a0]+")).filter(String::isNotEmpty)
