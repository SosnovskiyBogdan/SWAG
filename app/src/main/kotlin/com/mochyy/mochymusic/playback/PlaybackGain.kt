package com.mochyy.mochymusic.playback

import com.mochyy.mochymusic.eq.audio.VolumeCurve
import kotlin.math.pow

/** Control thread computes requests. Only the audio sink applies source normalization. */
internal object PlaybackGain {
    const val DUCK = 0.2f
    const val RECOVERY_STEPS = 16

    private fun unit(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    fun master(user: Float, muted: Boolean, focus: Float): Float =
        if (muted) 0f else unit(user) * unit(focus)

    // Bound the increment per update even if the UI thread misses a frame.
    fun recovery(start: Float, step: Int): Float {
        val x = step.coerceIn(0, RECOVERY_STEPS).toFloat() / RECOVERY_STEPS
        val t = x * x * (3f - 2f * x)
        return unit(start) + (1f - unit(start)) * t
    }

    /** The curve belongs to the slider. Preserve the audible share after the sink applies it. */
    fun request(master: Float, share: Float, curve: VolumeCurve): Float {
        val amount = unit(share)
        val factor = if (curve.enabled && amount > 0f && amount < 1f && curve.exponent.isFinite()) {
            amount.pow(1f / curve.exponent.coerceIn(1f, 5f))
        } else amount
        return unit(master) * factor
    }

    fun shareOf(request: Float, master: Float, curve: VolumeCurve): Float {
        if (master <= 0f) return 1f
        val fraction = unit(request / master)
        return if (curve.enabled && curve.exponent.isFinite()) fraction.pow(curve.exponent.coerceIn(1f, 5f)) else fraction
    }

    fun output(request: Float, curve: VolumeCurve?, replay: Float, track: Float, match: Float): Float {
        val user = unit(request)
        return unit(curve?.gain(user) ?: user) * unit(replay) * unit(track) * unit(match)
    }
}
