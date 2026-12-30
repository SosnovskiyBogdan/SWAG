package com.mochyy.mochymusic.playback

import org.junit.Test
import org.junit.Assert.*

class EnginePolicyTest {
    private val control = EnginePolicy()
    private fun attempt(ms: Long, buffered: Long, id: String = "a", speed: Float = 1f, stall: Boolean = false, enabled: Boolean = true) =
        control.early(id, ms, buffered * 1000, speed, stall, enabled)

    @Test fun rapidFill() {
        assertFalse(attempt(0, 20))
        assertTrue(attempt(130, 450))
    }
    @Test fun weakFill() {
        assertFalse(attempt(0, 0))
        assertFalse(attempt(700, 780))
        assertFalse(attempt(1100, 1150))
    }
    @Test fun speedAdjusted() {
        assertFalse(attempt(0, 900, speed = 2f))
        assertTrue(attempt(120, 1800, speed = 2f))
    }
    @Test fun trackChange() {
        assertFalse(attempt(0, 0))
        assertFalse(attempt(100, 750, "b"))
    }
    @Test fun conservativeRecovery() {
        assertFalse(attempt(0, 1000, stall = true))
        assertFalse(attempt(89999, 1000))
        assertTrue(attempt(90000, 1000))
    }
    @Test fun disabled() {
        assertFalse(attempt(0, 1000, enabled = false))
        assertFalse(attempt(10, 1000, speed = Float.NaN))
    }
    @Test fun waitExcludesPauseAndCancelledTracks() {
        val meter = BufferMeter()
        meter.event(0,true,false,true,false)
        meter.event(10,false,false,false,false)
        assertNull(meter.event(20,false,true,true,false))
        meter.event(30,true,false,true,false)
        meter.event(50,true,false,true,true)
        assertEquals(100L, meter.event(150,false,true,true,false)?.last)
    }
    @Test fun boundedHistory() {
        val meter = BufferMeter()
        var stats: BufferStats? = null
        for (n in 1L..70L) {
            meter.event(n*100,true,false,true,false)
            stats = meter.event(n*100+n,false,true,true,false)
        }
        assertEquals(BufferStats(60,40,67,70),stats)
    }

    @Test fun slowerSpeedIsNotNetworkProgress() {
        assertFalse(attempt(0, 600, speed = 2f))
        assertFalse(attempt(80, 600, speed = 1f))
        assertTrue(attempt(150, 850, speed = 1f))
    }
    @Test fun singleBurstNeedsAnObservationWindow() {
        assertFalse(attempt(0, 0))
        assertFalse(attempt(1, 500))
        assertTrue(attempt(60, 600))
    }
}
