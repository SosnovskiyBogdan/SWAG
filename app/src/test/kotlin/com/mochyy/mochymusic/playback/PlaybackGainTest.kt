package com.mochyy.mochymusic.playback

import com.mochyy.mochymusic.eq.audio.VolumeCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackGainTest {
    private val curves = listOf(VolumeCurve(), VolumeCurve(true, 2f, .8f), VolumeCurve(true, 5f, .6f))

    private fun heard(base: Float, share: Float, curve: VolumeCurve): Float =
        PlaybackGain.output(PlaybackGain.request(base, share, curve), curve, 1f, 1f, 1f)

    @Test fun muteWinsOverFocusRecoveryAndBothDecks() {
        for (i in 0..PlaybackGain.RECOVERY_STEPS) {
            val scale = PlaybackGain.recovery(PlaybackGain.DUCK, i)
            val master = PlaybackGain.master(.91f, true, scale)
            curves.forEach { curve ->
                assertEquals(0f, heard(master, .72f, curve), 0f)
                assertEquals(0f, heard(master, .28f, curve), 0f)
            }
        }
    }

    @Test fun restorationHasNoSingleJumpOrOvershoot() {
        for (start in listOf(.2f, .43f, .95f)) {
            var last = start
            for (step in 0..PlaybackGain.RECOVERY_STEPS) {
                val now = PlaybackGain.recovery(start, step)
                assertTrue(now in last..1f)
                assertTrue(now - last < .08f)
                last = now
            }
            assertEquals(1f, last, 0f)
        }
    }

    @Test fun noFullVolumeWriteDuringFocusRecoveryMidFade() {
        for (step in 0..PlaybackGain.RECOVERY_STEPS) {
            val master = PlaybackGain.master(.85f, false, PlaybackGain.recovery(.2f, step))
            curves.forEach { curve ->
                val expected = curve.gain(master)
                assertEquals(expected * .17f, heard(master, .17f, curve), .00001f)
                assertEquals(expected * .83f, heard(master, .83f, curve), .00001f)
            }
        }
    }

    @Test fun alignedCopiesDoNotSwellOrDipAtAnyShare() {
        for (step in 0..1000) {
            val share = step / 1000f
            curves.forEach { curve ->
                val sum = heard(.87f, share, curve) + heard(.87f, 1f - share, curve)
                assertEquals(curve.gain(.87f), sum, .00001f)
            }
        }
    }

    @Test fun startingNewFadePreservesCurrentLevel() {
        for (curve in curves) {
            val request = .39f
            val share = PlaybackGain.shareOf(request, .72f, curve)
            assertEquals(request, PlaybackGain.request(.72f, share, curve), .00001f)
        }
    }

    @Test fun sinkAppliesAttenuationExactlyOnce() {
        val curve = VolumeCurve(true, 2f, .8f)
        val requested = PlaybackGain.request(.8f, .5f, curve)
        val expected = .8f * .8f * .8f * .5f * .6f * .7f
        assertEquals(expected, PlaybackGain.output(requested, curve, .6f, 1f, .7f), .00001f)
        assertEquals(expected, PlaybackGain.output(requested, curve, 1f, .6f, .7f), .00001f)
    }

    @Test fun invalidControlsStayFiniteAndBounded() {
        for (value in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY, -2f, 7f)) {
            val base = PlaybackGain.master(value, false, 1f)
            assertTrue(base in 0f..1f)
            assertTrue(PlaybackGain.output(value, null, value, value, value) in 0f..1f)
        }
        assertEquals(0f, PlaybackGain.output(.9f, null, Float.NaN, 1f, 1f), 0f)
    }
}
