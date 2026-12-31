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

    private fun adaptive(bpm: Float, energy: Float): CrossmixPlan {
        val second = track(bpm, 204000)
        val analysis = requireNotNull(second.analysis)
        return CrossmixPlanner.plan(track(75f,163000),
            second.copy(analysis = analysis.copy(vibe = analysis.vibe.copy(energy = energy))),
            CrossmixSettings(style = CrossmixStyle.WaveAuto))
    }

    @Test fun adaptiveUsesLongBlendForClosePair() {
        val plan = adaptive(148f, .55f)
        assertEquals(CrossmixStyle.WaveAuto,plan.style)
        assertEquals(32,plan.lengthBeats)
        assertTrue(plan.beatMatched)
    }

    @Test fun adaptiveContractsOnEnergyChanges() {
        assertEquals(16,adaptive(148f,.8f).lengthBeats)
        assertEquals(8,adaptive(148f,.99f).lengthBeats)
    }

    @Test fun adaptiveFallbackHasNoFakeBeatLock() {
        val plan = adaptive(111f,.55f)
        assertFalse(plan.beatMatched)
        assertEquals(4800.0,plan.outBeatMs*plan.lengthBeats,.01)
        assertEquals(163000.0,plan.outMediaAt(plan.effectiveLengthBeats),1.0)
        assertEquals(1f,plan.inSpeed,.001f)
    }

    @Test fun adaptiveProtectsVoicesAndDistantKeys() {
        assertEquals(8,WaveMix.preferredBeats(.02f,null,.51f))
        assertEquals(8,WaveMix.preferredBeats(.02f,4,0f))
        assertEquals(16,WaveMix.preferredBeats(0f,2,.1f))
        assertEquals(32,WaveMix.preferredBeats(.03f,1,.01f))
    }

    @Test fun adaptiveNoAnalysisStartsAtBeginningOfNextSong() {
        val plan = CrossmixPlanner.plan(CrossmixTrackInput("a",120000,null,null),
            CrossmixTrackInput("b",130000,null,null),CrossmixSettings(style=CrossmixStyle.WaveAuto))
        assertEquals(0L,plan.inStartMs)
        assertFalse(plan.beatMatched)
        assertEquals(115200L,plan.outStartMs)
    }
}
