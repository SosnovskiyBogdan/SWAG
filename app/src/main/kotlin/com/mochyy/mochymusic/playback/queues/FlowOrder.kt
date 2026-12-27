package com.mochyy.mochymusic.playback.queues

/** Keep provider order within a short window and carry recent artists across pages. */
internal class FlowOrder(
    private val recent: Set<String> = emptySet(),
    private val preferred: Set<String> = emptySet(),
    private val taste: (String) -> Int = { 0 },
) {
    private val seen = linkedSetOf<String>()
    private val artists = ArrayDeque<String>()
    private data class Candidate<T>(val item: T, val id: String, val artist: String, val penalty: Int)

    fun <T> arrange(items: List<T>, id: (T) -> String, artist: (T) -> String): List<T> {
        val window = ArrayList<Candidate<T>>(12)
        val page = HashSet<String>()
        val input = items.iterator()
        return buildList {
            while (true) {
                while (window.size < 12 && input.hasNext()) {
                    val item = input.next()
                    val key = id(item)
                    if (key.isBlank() || key in seen || !page.add(key)) continue
                    val penalty = (if (key in recent) 10 else 0) - (if (key in preferred) 6 else 0) - taste(key).coerceIn(-10, 10)
                    window.add(Candidate(item, key, artist(item).trim().lowercase(), penalty))
                }
                if (window.isEmpty()) break
                val best = window.indices.minBy { index ->
                    val candidate = window[index]
                    val distance = if (candidate.artist.isEmpty()) -1 else artists.indexOf(candidate.artist)
                    index + candidate.penalty + (if (distance < 0) 0 else 30 - distance * 8)
                }
                val next = window.removeAt(best)
                add(next.item)
                seen.add(next.id)
                if (seen.size > 400) seen.remove(seen.first())
                artists.addFirst(next.artist)
                if (artists.size > 3) artists.removeLast()
            }
        }
    }
}
