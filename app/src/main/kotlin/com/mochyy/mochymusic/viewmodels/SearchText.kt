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

private const val latinBoard = "qwertyuiop[]asdfghjkl;'zxcvbnm,."
private const val russianBoard = "йцукенгшщзхъфывапролджэячсмитьбю"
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
