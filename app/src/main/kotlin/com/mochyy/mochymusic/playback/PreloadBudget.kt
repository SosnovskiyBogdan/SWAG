package com.mochyy.mochymusic.playback

internal fun preloadDelayMs(constrained: Boolean, bufferedMs: Long, speed: Float = 1f): Long = when {
    constrained -> 4000L
    speed.isFinite() && speed > 0f && bufferedMs >= 12000.0 * speed -> 900L
    else -> 1800L
}

// getCachedBytes may include disjoint spans. Only the contiguous prefix is safe to skip.
internal fun preloadOffset(total: Long, wanted: Long, prefix: Long): Long =
    if (total <= 0 || wanted <= 0) 0L else prefix.coerceIn(0L, minOf(total, wanted))

internal fun preloadTarget(total: Long, requested: Long): Long =
    if (total > 0) minOf(total, requested) else requested
