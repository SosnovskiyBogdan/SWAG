package com.mochyy.mochymusic.playback

import kotlin.math.abs
import kotlin.math.roundToLong

internal data class DjCue(val bpm: Float?, val key: String?)
internal fun djDistance(a: DjCue?, b: DjCue?, duration: Int, previousDuration: Int): Int {
    val fallback = abs(duration.coerceIn(100,360) - previousDuration)
    val from = a?.bpm
    val to = b?.bpm
    val tempo = if (from != null && to != null && from in 45f..230f && to in 45f..230f)
        (minOf(abs(from-to),abs(from*2-to),abs(from-to*2))*3).toInt() + fallback/10
    else if (from == null) fallback else 45 + fallback/3
    return tempo - if (a?.key != null && a.key == b?.key) 18 else 0
}

internal data class FadePlan(val duration: Long, val skipIntro: Long)
internal fun autoFade(bpm: Float?, length: Long, tailAt: Long?, introMs: Long?): FadePlan {
    val bars = if (bpm != null && bpm in 45f..230f) (480000f/bpm).roundToLong().coerceIn(2500L,6500L) else 5000L
    val silence = if (tailAt != null && tailAt > 0) (length-tailAt).coerceIn(0L,2000L) else 0L
    return FadePlan((bars+silence).coerceAtMost(8000L), (introMs ?: 0L).coerceIn(0L,3000L))
}

/** One shared envelope for both decks. The overlap has some headroom for correlated transients. */
internal fun fadeLevel(progress: Float): Float {
    val t = progress.coerceIn(0f,1f)
    val eased = t*t*(3f-2f*t)
    val headroom = 1f - 0.48f * eased * (1f-eased)
    return (kotlin.math.sin(eased * Math.PI * .5) * headroom).toFloat()
}

internal fun fadeStep(elapsed: Long, playing: Boolean, duration: Long): Long =
    if (!playing) 0L else elapsed.coerceIn(0L, (duration / 25L).coerceIn(16L, 48L))

// Require a useful overlap and a short safety margin before handing off the audio session.
// Media3 reports media time, while a fade runs on the playback clock.
internal fun preparedFadeMs(left: Long, planned: Long, buffered: Long, speed: Float): Long {
    if (left < 500L || planned <= 0L || buffered <= 0L || !speed.isFinite() || speed <= 0f) return 0L
    val duration = minOf(left - 100L, planned)
    val available = (buffered / speed.toDouble()).toLong()
    return if (available >= duration + 250L) duration else 0L
}
