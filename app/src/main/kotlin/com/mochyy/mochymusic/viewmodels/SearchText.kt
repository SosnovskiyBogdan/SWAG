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
