package com.mochyy.mochymusic.importer

// Reorder only source slots. Keep local additions and repeated entries untouched.
internal fun sourcePositions(current: List<String>, source: List<String>): IntArray {
    val first = HashMap<String, Int>()
    current.forEachIndexed { index, id -> first.putIfAbsent(id, index) }
    val indices = source.distinct().mapNotNull { first[it] }
    val slots = indices.sorted()
    val result = IntArray(current.size) { it }
    indices.forEachIndexed { n, index -> result[index] = slots[n] }
    return result
}
