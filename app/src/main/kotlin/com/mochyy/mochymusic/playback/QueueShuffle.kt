package com.mochyy.mochymusic.playback

internal enum class QueueKind { REGULAR, MANUAL, AUTOPLAY }

/** Preserve history and manual FIFO. Only randomise ordinary entries, independently by source. */
internal fun queueShuffleOrder(
    size: Int,
    current: Int,
    originalSize: Int,
    keepHistory: Boolean,
    kind: (Int) -> QueueKind,
): IntArray {
    require(current in 0 until size)
    val order = IntArray(size)
    val original = ArrayList<Int>()
    val added = ArrayList<Int>()
    val autoplay = ArrayList<Int>()
    var pos = 0
    if (keepHistory) for (i in 0 until current) order[pos++] = i
    order[pos++] = current
    for (i in (if (keepHistory) current + 1 else 0) until size) {
        if (i == current) continue
        val entry = kind(i)
        when {
            entry == QueueKind.AUTOPLAY -> autoplay.add(i)
            entry == QueueKind.MANUAL && i > current -> order[pos++] = i
            i < originalSize -> original.add(i)
            else -> added.add(i)
        }
    }
    original.shuffle()
    added.shuffle()
    for (group in listOf(original, added, autoplay)) {
        for (index in group) order[pos++] = index
    }
    return order
}
