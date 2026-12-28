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
}
