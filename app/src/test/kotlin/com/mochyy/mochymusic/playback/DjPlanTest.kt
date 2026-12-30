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
}
