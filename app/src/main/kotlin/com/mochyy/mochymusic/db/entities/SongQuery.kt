package com.mochyy.mochymusic.db.entities

private fun String.foldSong() = lowercase().replace('ё', 'е')

internal class SongQuery(input: String) {
    private data class Term(val key: String, val value: String, val exclude: Boolean)
    private val terms = tokenize(input.foldSong()).map { token ->
        val exclude = token.startsWith('-') && token.length > 1
        val raw = (if (exclude) token.drop(1) else token).replace("\"", "")
        val key = raw.substringBefore(':', "")
        if (key in fields && raw.substringAfter(':').isNotEmpty()) Term(key, raw.substringAfter(':'), exclude)
        else Term("", raw, exclude)
    }.toList()

    fun matches(title: String, artists: List<String>, album: String?, genre: String?, year: Int?,
                duration: Int?, explicit: Boolean, video: Boolean, liked: Boolean = false,
                local: Boolean = false, downloaded: Boolean = false, plays: Long? = null, folder: String? = null): Boolean {
        fun String?.has(text: String) = this?.foldSong()?.contains(text) == true
        return terms.all { (key, v, exclude) ->
            val found = when (key) {
                "трек" -> title.has(v)
                "артист" -> artists.any { it.has(v) }
                "альбом" -> album.has(v)
                "жанр" -> genre.has(v)
                "папка" -> folder.has(v)
                "год" -> year != null && year in (v.substringBefore('-').toIntOrNull() ?: return false)..
                    (v.substringAfter('-').toIntOrNull() ?: return false)
                "до", "от" -> {
                    val minutes = v.toIntOrNull() ?: return false
                    duration != null && duration > 0 && minutes >= 0 &&
                        (if (key == "до") duration <= minutes * 60L else duration >= minutes * 60L)
                }
                else -> when (v) {
                    "#лайк" -> liked
                    "#файл" -> local
                    "#скачано" -> downloaded
                    "#видео" -> video
                    "#аудио" -> !video
                    "#18+" -> explicit
                    "#без18+" -> !explicit
                    "#новые" -> plays == 0L
                    else -> title.has(v) || artists.any { it.has(v) } || album.has(v) || genre.has(v) || year?.toString() == v
                }
            }
            found != exclude
        }
    }

    companion object {
        private val fields = setOf("трек", "артист", "альбом", "жанр", "папка", "год", "до", "от")
        private fun tokenize(text: String): List<String> = buildList {
            var quoted = false
            var start = 0
            text.forEachIndexed { index, c ->
                if (c == '"') quoted = !quoted
                if (!quoted && c.isWhitespace()) {
                    if (index > start) add(text.substring(start, index))
                    start = index + 1
                }
            }
            if (start < text.length) add(text.substring(start))
        }
        private val last = ThreadLocal<Pair<String, SongQuery>>()
        fun cached(text: String): SongQuery = last.get()?.takeIf { it.first == text }?.second
            ?: SongQuery(text).also { last.set(text to it) }
    }
}
