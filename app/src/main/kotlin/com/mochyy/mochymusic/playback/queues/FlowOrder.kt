package com.mochyy.mochymusic.playback.queues

/** Keep provider order within a short window and carry recent artists across pages. */
internal class FlowOrder(
    private val recent: Set<String> = emptySet(),
    private val preferred: Set<String> = emptySet(),
    private val artistTaste: (String) -> Int = { 0 },
    private val discovery: Int? = null,
    private val familiar: Set<String> = emptySet(),
    private val taste: (String) -> Int = { 0 },
) {
    // A track station keeps the catalog's similarity ranking, even across pages.
    fun <T> related(items: List<T>, id: (T) -> String): List<T> =
        items.filter { item ->
            val key = id(item)
            key.isNotBlank() && seen.add(key)
        }

    private var quota = 50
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
                    val name = artist(item).trim().lowercase().removeSuffix(" - topic").removeSuffix(" official")
                    val affinity = taste(key).coerceIn(-10, 10)
                    // Strong skips and recent replays wait behind a full window of alternatives.
                    val penalty = (if (key in recent) 32 else 0) + (if (affinity <= -8) 23 else 0) -
                        (if (key in preferred && affinity >= 0) 5 else 0) - affinity - artistTaste(name).coerceIn(-4, 4)
                    window.add(Candidate(item, key, name, penalty))
                }
                if (window.isEmpty()) break
                val target = discovery?.coerceIn(0, 100)
                if (target != null) quota += target
                val wantNew = quota >= 100
                if (wantNew) quota -= 100
                val best = window.indices.minBy { index ->
                    val candidate = window[index]
                    val distance = if (candidate.artist.isEmpty()) -1 else artists.indexOf(candidate.artist)
                    val mismatch = target != null && (candidate.id in familiar) == wantNew
                    index + candidate.penalty + (if (mismatch) 19 else 0) + (if (distance < 0) 0 else 30 - distance * 8)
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

private val edition = Regex("""(?i)\s*[\[(](?:official (?:music )?(?:video|audio)|lyrics?|remaster(?:ed)?(?: \d{4})?|sped up|slowed|radio edit)[\])]\s*""")
internal fun recordingKey(title: String, artist: String, fallback: String): String {
    val name = title.replace(edition, "").trim().lowercase()
    val credit = artist.trim().lowercase().removeSuffix(" - topic")
    return if (name.isEmpty() || credit.isEmpty()) fallback else "$credit|$name"
}

internal fun <T> blendDiscovery(known: List<T>, fresh: List<T>, percent: Int): List<T> = buildList {
    val familiar = known.iterator()
    val new = fresh.iterator()
    var quota = 50
    while (familiar.hasNext() || new.hasNext()) {
        quota += percent.coerceIn(0, 100)
        val discover = quota >= 100
        if (discover) quota -= 100
        add(if (new.hasNext() && (discover || !familiar.hasNext())) new.next() else familiar.next())
    }
}
