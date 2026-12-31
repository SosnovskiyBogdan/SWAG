package com.mochyy.mochymusic.ui.player.studio

internal const val FinishCount = 5
internal fun selectedFinish(saved: String, name: String): Int =
    saved.split(',').firstOrNull { it.substringBefore('=') == name }
        ?.substringAfter('=')?.toIntOrNull()?.takeIf { it in 0 until FinishCount } ?: 0

internal fun changeFinish(saved: String, name: String, row: Int): String {
    require(row in 0 until FinishCount)
    val others = saved.split(',').filter { it.isNotBlank() && it.substringBefore('=') != name }
    return (if (row == 0) others else others + "$name=$row").joinToString(",")
}
