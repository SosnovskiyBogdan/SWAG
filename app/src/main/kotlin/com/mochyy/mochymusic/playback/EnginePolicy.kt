package com.mochyy.mochymusic.playback

/** Only shorten the initial wait when the buffer is filling faster than playback. */
internal class EnginePolicy {
    private var period: Any? = null
    private var since = 0L
    private var initial = 0L
    private var last = 0L
    private var previousSpeed = 0f
    private var conservativeUntil = 0L

    fun reset() { period = null }

    fun early(id: Any, now: Long, bufferedUs: Long, speed: Float, rebuffer: Boolean, eligible: Boolean): Boolean {
        if (rebuffer) conservativeUntil = now + 90000
        if (!eligible || rebuffer || now < conservativeUntil || !speed.isFinite() || speed <= 0 || bufferedUs < 0) {
            reset()
            return false
        }
        val duration = (bufferedUs / speed.toDouble()).toLong()
        // Changing playback speed resizes the same buffer without downloading any bytes.
        if (id != period || speed != previousSpeed || duration < last || now < since) {
            previousSpeed = speed
            period = id
            since = now
            initial = duration
        }
        last = duration
        val elapsed = now - since
        val gain = duration - initial
        // A prefilled first sample has no rate evidence. Keep a larger margin in that case.
        val enough = duration >= 900000 && elapsed == 0L ||
            duration >= 450000 && elapsed in 30..1000 && gain >= elapsed * 3000 ||
            duration >= 750000 && elapsed in 30..1000 && gain >= elapsed * 1800
        if (enough) reset()
        return enough
    }
}

internal data class BufferStats(val samples: Int = 0, val median: Long = 0, val p95: Long = 0, val last: Long = 0)

internal class BufferMeter {
    private val waits = ArrayDeque<Long>()
    private var start: Long? = null

    fun event(now: Long, buffering: Boolean, ready: Boolean, playingRequested: Boolean, changed: Boolean): BufferStats? {
        if (changed || !playingRequested) start = null
        if (!playingRequested) return null
        if (buffering) {
            if (start == null) start = now
            return null
        }
        val begin = start ?: return null
        start = null
        if (!ready || now < begin) return null
        if (waits.size == 60) waits.removeFirst()
        waits.addLast(now - begin)
        val sorted = waits.sorted()
        return BufferStats(sorted.size, sorted[(sorted.size - 1) / 2],
            sorted[(sorted.size * 95 - 1) / 100], waits.last())
    }
}
