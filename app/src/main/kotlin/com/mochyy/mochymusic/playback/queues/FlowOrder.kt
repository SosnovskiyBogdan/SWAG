package com.mochyy.mochymusic.playback.queues

/** Session state is deliberately scoped to one queue. A new play starts a fresh mix. */
internal class FlowOrder(private val recent: Set<String> = emptySet()) {
    private val seen = linkedSetOf<String>()
    private val artists = ArrayDeque<String>()

    fun <T> arrange(items: List<T>, id: (T) -> String, artist: (T) -> String): List<T> {
        val pending = items.distinctBy(id).filterNot { id(it) in seen }.toMutableList()
        return buildList {
            while (pending.isNotEmpty()) {
                // Keep the provider's ranking within short windows. Penalize rapid artist
                // repeats more heavily than a track already heard in the previous session.
                val best = (0 until minOf(12, pending.size)).minBy { index ->
                    val item = pending[index]
                    val key = artist(item).trim().lowercase()
                    val distance = if (key.isEmpty()) -1 else artists.indexOf(key)
                    index + (if (distance < 0) 0 else 24 - distance * 6) +
                        (if (id(item) in recent) 9 else 0)
                }
                val next = pending.removeAt(best)
                add(next)
                seen.add(id(next))
                if (seen.size > 400) seen.remove(seen.first())
                artists.addFirst(artist(next).trim().lowercase())
                if (artists.size > 3) artists.removeLast()
            }
        }
    }
}
