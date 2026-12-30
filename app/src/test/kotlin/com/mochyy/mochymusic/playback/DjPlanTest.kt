package com.mochyy.mochymusic.playback
import org.junit.Test
class DjPlanTest {
    @Test fun avoidsTempoJumps() {
        val a = DjCue(120f,"Am")
        check(djDistance(a,DjCue(60f,"Am"),210,210) < djDistance(a,DjCue(90f,"C"),210,210))
        check(djDistance(a,DjCue(120f,"Am"),210,210) < djDistance(a,DjCue(120f,"G"),210,210))
    }
    @Test fun fallbackAndBounds() {
        check(autoFade(null,200000,null,null) == FadePlan(5000,0))
        check(autoFade(120f,200000,199000,900) == FadePlan(5000,900))
        check(autoFade(45f,200000,100000,90000) == FadePlan(8000,3000))
    }
    @Test fun noBoostOrReversalDuringOverlap() {
        var last=0f
        for (frame in 0..1000) {
            val t=frame/1000f
            val a=fadeLevel(t)
            val b=fadeLevel(1f-t)
            check(a>=last && a-last < .003f)
            check(a*a+b*b <= 1.00001f)
            last=a
        }
        check(fadeLevel(0f)==0f && last==1f)
    }
    @Test fun pausesAndLateFrames() {
        check(fadeStep(10000L,false,5000L)==0L)
        check(fadeStep(2000L,true,5000L)==48L)
        check(fadeStep(16L,true,5000L)==16L)
        check(fadeStep(2000L,true,400L)==16L)
    }

    @Test fun enoughBuffer() {
        check(preparedFadeMs(5000,5000,5150,1f)==4900L)
        check(preparedFadeMs(5000,5000,5149,1f)==0L)
    }
    @Test fun lateStart() {
        check(preparedFadeMs(1500,5000,2000,1f)==1400L)
        check(preparedFadeMs(499,5000,2000,1f)==0L)
    }
    @Test fun speedAndSafety() {
        check(preparedFadeMs(5000,5000,5200,2f)==0L)
        check(preparedFadeMs(5000,5000,10300,2f)==4900L)
        check(preparedFadeMs(5000,5000,20000,Float.NaN)==0L)
        check(preparedFadeMs(5000,5000,-1,1f)==0L)
    }

    @Test fun alignsMidpointAndPreservesIntro() {
        val base = FadePlan(4000, 300)
        val plan = pairedFade(base, 200000, 1f, 120f, 120f,
            longArrayOf(197600, 198100, 198600), longArrayOf(1800, 2300, 2800))
        check(plan.skipIntro == 300L)
        check(200000L - plan.duration + 2300L - plan.skipIntro == 198100L)
    }

    @Test fun tempoClashUsesShortOverlapButHalfTimeDoesNot() {
        val base = FadePlan(4000, 0)
        check(pairedFade(base, 200000, 1f, 120f, 95f, null, null).duration == 2000L)
        check(pairedFade(base, 200000, 1f, 120f, 60f, null, null) == base)
    }

    @Test fun speedConvertsMediaGridToPlaybackClock() {
        val base = FadePlan(4000, 200)
        check(pairedFade(base, 200000, 2f, 120f, null, null, null) == FadePlan(2000, 200))
        check(pairedFade(base, 200000, 0.25f, 120f, null, null, null).duration == 8000L)
        check(pairedFade(base, 200000, Float.NaN, null, null, null, null) == base)
    }

    @Test fun staleGridCannotMoveFadeOutOfRange() {
        val base = FadePlan(4000, 0)
        check(pairedFade(base, 200000, 1f, 120f, 120f, longArrayOf(16000), longArrayOf(2000)) == base)
    }
}
