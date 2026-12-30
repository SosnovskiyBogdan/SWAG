package com.mochyy.mochymusic.utils

/** Compare occurrences, including repeated tracks. A simple insertion is not a reorder. */
internal data class PlaylistDelta(
    val added: List<Int>,
    val removed: List<Int>,
    val moved: List<Pair<Int, Int>>,
)

internal fun playlistDelta(before: List<String>, after: List<String>): PlaylistDelta {
    val slots = HashMap<String, ArrayDeque<Int>>()
    before.forEachIndexed { index, id -> slots.getOrPut(id) { ArrayDeque() }.addLast(index) }
    val added = mutableListOf<Int>()
    val kept = mutableListOf<Pair<Int, Int>>()
    after.forEachIndexed { index, id ->
        val old = slots[id]?.removeFirstOrNull()
        if (old == null) added += index else kept += old to index
    }
    val original = kept.map { it.first }.sorted()
    return PlaylistDelta(added, slots.values.flatten().sorted(), kept.filterIndexed { rank, row -> row.first != original[rank] })
}
