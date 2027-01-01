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

    private fun relay(a: CrossmixTrackInput, b: CrossmixTrackInput) =
        CrossmixPlanner.plan(a, b, CrossmixSettings(style = CrossmixStyle.Relay))

    @Test fun relayOverlapsNearEnd() {
        for ((a,b) in listOf(120f to 120f, 75f to 148f, 128f to 126f)) {
            val plan = relay(track(a,163000), track(b,204000))
            assertEquals(CrossmixStyle.Relay, plan.style)
            assertTrue("$a to $b", plan.beatMatched)
            assertEquals(8, plan.lengthBeats - plan.swapBeat)
            assertTrue(163000 - plan.outMediaAt(plan.effectiveLengthBeats) in 0.0..(8 * plan.outBeatMs + 1))
            assertTrue(plan.inStartMs >= 0L)
        }
    }

    @Test fun relayFallbackKeepsIntro() {
        val plan = relay(track(75f,163000), track(111f,204000))
        assertFalse(plan.beatMatched)
        assertEquals(0L,plan.inStartMs)
        assertTrue(163000 - plan.outStartMs in 9000L..12000L)
        assertEquals(0L, plan.outMediaAt(plan.effectiveSwapBeat).toLong() % 3200L)
    }

    @Test fun relayShortIncoming() {
        val plan = relay(CrossmixTrackInput("a",120000,null,null), CrossmixTrackInput("b",6000,null,null))
        assertEquals(117000L,plan.outStartMs)
        assertEquals(0L,plan.inStartMs)
    }

    @Test fun relayPowerAndBass() {
        val a = FxParams()
        val b = FxParams()
        for (length in CrossmixStyle.Relay.lengths) {
            val swap = length - 8
            for (i in 0..length*20) {
                val beat = i / 20f
                CrossmixStyle.Relay.evaluate(CrossmixRole.Outgoing,beat,length.toFloat(),swap.toFloat(),0,a)
                CrossmixStyle.Relay.evaluate(CrossmixRole.Incoming,beat,length.toFloat(),swap.toFloat(),0,b)
                assertEquals(1f,a.gain*a.gain+b.gain*b.gain,.001f)
                assertEquals(1f,a.bassCut+b.bassCut,.001f)
                if (i == swap*20) assertEquals(0f,b.bassCut,.001f)
                if (i in 1 until length*20) assertTrue(a.gain > 0 && b.gain > 0)
            }
        }
    }

    @Test fun relayWithUnknownVocalsUsesModerateOverlap() {
        assertEquals(24, relay(track(120f,163000),track(120f,204000)).lengthBeats)
    }

    @Test fun relayKeepsIntroAndAdaptsToEnergy() {
        val next = track(120f, 204000)
        val data = requireNotNull(next.analysis)
        for ((energy, beats) in listOf(.55f to 32, .8f to 24, .99f to 16)) {
            val plan = relay(track(120f,163000), next.copy(analysis =
                data.copy(vocal = FloatArray(204), vibe = data.vibe.copy(energy = energy))))
            assertTrue(plan.beatMatched)
            assertEquals(beats, plan.lengthBeats)
            assertTrue(plan.inMediaAt(0f) <= 2000.0)
        }
    }

    @Test fun relayReservesTimeAfterSilentIntro() {
        val next = track(120f, 10000)
        val plan = relay(track(120f,163000), next.copy(analysis =
            requireNotNull(next.analysis).copy(leadingSilenceEndMs = 6000L)))
        assertFalse(plan.beatMatched)
        assertEquals(6000L,plan.inStartMs)
        assertEquals(161000L,plan.outStartMs)
    }

    @Test fun fallbackProtectsSimultaneousVocals() {
        val a = track(75f,163000)
        val b = track(111f,204000)
        val vocalA = a.copy(analysis = requireNotNull(a.analysis).copy(vocal=FloatArray(163){1f}))
        val vocalB = b.copy(analysis = requireNotNull(b.analysis).copy(vocal=FloatArray(204){1f}))
        val plan = relay(vocalA,vocalB)
        assertFalse(plan.beatMatched)
        assertEquals((.85f * .85f - .28f) * 1.2f,plan.yieldAmount,.001f)
        assertEquals(0f,relay(a,b).yieldAmount,.001f)
    }

    @Test fun fallbackChoosesShortClearWindow() {
        val a = track(120f,162000)
        val b = track(97f,204000)
        val sung = a.copy(analysis = requireNotNull(a.analysis).copy(vocal=FloatArray(162){if(it<158) 1f else 0f}))
        val next = b.copy(analysis = requireNotNull(b.analysis).copy(vocal=FloatArray(204){1f}))
        val plan = relay(sung,next)
        assertFalse(plan.beatMatched)
        assertEquals(158000L,plan.outStartMs)
        assertEquals(0f,plan.yieldAmount,.001f)
    }

    @Test fun shortOutgoingNeverLostToFade() {
        val plan = relay(CrossmixTrackInput("short", 3000, null,null),track(120f,180000))
        assertEquals(2000L,plan.outStartMs)
    }

    @Test fun incomingBarsCanLeadUnanalysedExit() {
        val plan = relay(CrossmixTrackInput("a", 95000,null,null),track(120f,180000))
        assertFalse(plan.beatMatched)
        assertEquals(0L,plan.inCueMs % 2000L)
        assertEquals(0L,plan.inStartMs)
    }

    @Test fun badSilenceMarkersDoNotSeekPastEnd() {
        val next = track(111f,10000)
        val plan = relay(track(75f,163000),next.copy(analysis =
            requireNotNull(next.analysis).copy(leadingSilenceEndMs=11000)))
        assertEquals(0L, plan.inStartMs)
    }

    @Test fun nanVocalsDoNotBreakFade() {
        val next = track(111f,210000)
        val plan = relay(track(75f,163000),next.copy(analysis =
            requireNotNull(next.analysis).copy(vocal=FloatArray(210){ Float.NaN })))
        assertTrue(plan.yieldAmount.isFinite())
    }

    @Test fun relayHasContinuousSlopeAtHandoff() {
        val fx = FxParams()
        for (n in listOf(16,24,32)) {
            val swap = (n-8).toFloat()
            fun gain(t:Float):Float {
                CrossmixStyle.Relay.evaluate(CrossmixRole.Incoming,t,n.toFloat(),swap,0,fx)
                return fx.gain
            }
            assertEquals(gain(swap)-gain(swap-.01f),gain(swap+.01f)-gain(swap),.00001f)
        }
    }

    @Test fun matrixHonoursBounds() {
        for (a in listOf(63f,75f,92f,120f,150f,180f)) for (b in listOf(75f,91f,122f,148f,170f)) {
            val plan = relay(track(a,162777),track(b,191000))
            assertTrue(plan.outStartMs >= 81000)
            assertTrue(plan.inStartMs >= 0)
            assertTrue(plan.outMediaAt(plan.effectiveLengthBeats) <= 162778.0)
            assertTrue(plan.inSpeed.isFinite() && plan.outSpeed.isFinite())
            assertEquals(CrossmixStyle.Relay,plan.style)
        }
    }

    @Test fun audiblePickupBeforeSwap() {
        val fx = FxParams()
        for (length in listOf(16,24,32)) {
            val swap = (length - 8).toFloat()
            CrossmixStyle.Relay.evaluate(CrossmixRole.Incoming,swap/4,length.toFloat(),swap,0,fx)
            assertTrue(fx.gain > .19f)
            assertTrue(fx.lowCutHz < 130f)
        }
    }

    @Test fun latePreparationReservesEnoughTime() {
        val plan = CrossmixPlanner.plan(track(120f,180000),track(120f,205000),
            CrossmixSettings(style=CrossmixStyle.Relay),earliestStartMs=173000)
        assertTrue(plan.outMediaAt(plan.inStartBeat) >= 173000)
        assertFalse(plan.beatMatched)
        assertTrue(plan.outBeatMs*plan.lengthBeats >= 3000)
    }

    @Test fun earlyExitHasAudibleLead() {
        val plan = relay(track(120f,180000),track(120f,205000))
        assertTrue(plan.beatMatched)
        assertTrue(plan.outStartMs <= 165000)
        assertTrue(plan.outMediaAt(plan.effectiveLengthBeats) <= 178000)
    }

    @Test fun unmatchedWithNoDataStillOverlaps() {
        val plan = relay(CrossmixTrackInput("a",180000,null,null),CrossmixTrackInput("b",190000,null,null))
        assertEquals(169000L,plan.outStartMs)
        assertFalse(plan.beatMatched)
        assertEquals(0L,plan.inStartMs)
    }
}
