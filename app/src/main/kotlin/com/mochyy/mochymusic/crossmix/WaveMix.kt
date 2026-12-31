package com.mochyy.mochymusic.crossmix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Eight bars of 4/4. The incoming track starts under the old one, with
 * the handover at bar five. No allocations on the audio thread. */
internal object WaveMix {
    const val beats = 32
    fun fits(ms: Double, matched: Boolean) = matched && ms in 8_000.0..28_000.0
    // Pick a musical length before scoring actual downbeats and vocal overlap.
    fun preferredBeats(energyJump: Float, keyDistance: Int?, voiceOverlap: Float): Int = when {
        energyJump >= .36f || voiceOverlap >= .46f || (keyDistance ?: 0) >= 4 -> 8
        energyJump >= .18f || voiceOverlap >= .18f || (keyDistance ?: 0) >= 2 -> 16
        else -> 32
    }

    fun adaptiveFits(beats: Int, ms: Double, matched: Boolean): Boolean =
        matched && (beats == 8 || beats == 16 || beats == 32) && ms in 3000.0..28000.0

    private fun ease(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }
    fun gain(p: Float, outgoing: Boolean): Float {
        // A quiet two-bar introduction; accelerate into the middle, then release.
        val phase = when {
            p <= .25f -> .19f * ease(p * 4f)
            p < .75f -> .19f + .62f * ease((p - .25f) * 2f)
            else -> .81f + .19f * ease((p - .75f) * 4f)
        } * (PI / 2)
        return (if (outgoing) cos(phase) else sin(phase)).toFloat().coerceIn(0f,1f)
    }
    fun bassCut(p: Float, outgoing: Boolean): Float {
        val transfer = ease((p - .375f) * 8f)
        return if (outgoing) transfer else 1f - transfer
    }
    fun sweep(p: Float) = ease((p - .375f) / .375f)
}
