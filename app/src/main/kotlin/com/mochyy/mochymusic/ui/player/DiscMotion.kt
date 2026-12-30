package com.mochyy.mochymusic.ui.player

internal fun recordOpacity(progress: Float, lyrics: Float): Float {
    fun ease(raw: Float): Float {
        val t = raw.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    return ease(progress / 0.24f) * (1f - ease((lyrics - 0.10f) / 0.40f))
}

internal fun spinStepSeconds(delta: Long) = delta.coerceIn(0L, 33_333_334L) / 1_000_000_000f

internal class MotionSample {
    private var last = -1L
    private var nanos = 0L
    var frames = 0
        private set
    var slow = 0
        private set
    val fps: Int get() = if (nanos == 0L) 0 else ((frames * 1e9 / nanos) + 0.5).toInt()

    fun frame(time: Long) {
        if (last >= 0 && time > last) {
            val delta = time - last
            frames++
            nanos += delta
            if (delta > 33_500_000L) slow++
        }
        last = time
    }
}
