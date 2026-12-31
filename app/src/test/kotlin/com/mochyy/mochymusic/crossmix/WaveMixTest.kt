package com.mochyy.mochymusic.crossmix

import org.junit.Assert.*
import org.junit.Test

class WaveMixTest {
    @Test fun eightBarsOfFourAtReferenceTempo() {
        assertEquals(32, WaveMix.beats)
        val duration = 60000.0 / 75 * WaveMix.beats
        assertEquals(25600.0, duration, .01)
        assertTrue(WaveMix.fits(duration, true))
        assertFalse(WaveMix.fits(duration, false))
        assertFalse(WaveMix.fits(32000.0, true))
        assertFalse(WaveMix.fits(6000.0, true))
    }

    @Test fun powerAndEndpoints() {
        var previous = 0f
        repeat(3201) {
            val p = it / 3200f
            val a = WaveMix.gain(p,true)
            val b = WaveMix.gain(p,false)
            assertEquals(1f, a*a + b*b, .00001f)
            assertTrue(b >= previous && b - previous < .002f)
            previous = b
        }
        assertEquals(0f,WaveMix.gain(-1f,false),.00001f)
        assertEquals(0f,WaveMix.gain(1f,true),.00001f)
        assertEquals(1f,WaveMix.gain(2f,false),.00001f)
    }

    @Test fun bassTransferCompletesAtFifthBar() {
        for (i in 0..320) {
            val p = i / 320f
            assertEquals(1f,WaveMix.bassCut(p,true)+WaveMix.bassCut(p,false),.00001f)
        }
        assertEquals(0f,WaveMix.bassCut(.375f,true),.001f)
        assertEquals(1f,WaveMix.bassCut(.5f,true),.001f)
        assertEquals(1f,WaveMix.sweep(.75f),.001f)
    }
}
