package com.mochyy.mochymusic.crossmix

import org.junit.Assert.*
import org.junit.Test

class WavePlannerTest {
    private fun track(bpm: Float, duration: Long): CrossmixTrackInput {
        val count = (duration * bpm / 60000).toInt()
        val envelope = FloatArray(240) { .55f }
        val analysis = TrackAnalysis(duration,true,bpm,1f,
            LongArray(count) { kotlin.math.round(it*60000.0/bpm).toLong() },
            IntArray(count/4) { it*4 }, intArrayOf(0,8,16,24,32),
            null,0f,0L,duration,envelope,envelope,envelope,Vibe(.55f,.6f,.5f,.5f,false))
        return CrossmixTrackInput("test-$bpm",duration,analysis,null)
    }

    @Test fun referencePairUsesFullTransition() {
        val plan = CrossmixPlanner.plan(track(75f,163000),track(148f,204000),
            CrossmixSettings(style = CrossmixStyle.WaveEight))
        assertEquals(CrossmixStyle.WaveEight, plan.style)
        assertTrue(plan.beatMatched)
        assertEquals(32, plan.lengthBeats)
        assertEquals(16, plan.swapBeat)
        assertEquals(25600.0,plan.outBeatMs * plan.lengthBeats,50.0)
        assertTrue(plan.inStartMs >= 0L)
    }

    @Test fun mismatchedBeatsDoNotForceLongOverlay() {
        val plan = CrossmixPlanner.plan(track(75f,163000),track(111f,204000),
            CrossmixSettings(style = CrossmixStyle.WaveEight))
        assertNotEquals(CrossmixStyle.WaveEight, plan.style)
    }
}
