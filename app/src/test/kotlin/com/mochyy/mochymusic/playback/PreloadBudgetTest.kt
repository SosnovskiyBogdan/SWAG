package com.mochyy.mochymusic.playback

import org.junit.Assert.*
import org.junit.Test

class PreloadBudgetTest {
    @Test fun priority() {
        assertEquals(4000L, preloadDelayMs(true,60000))
        assertEquals(1800L, preloadDelayMs(false,11999))
        assertEquals(900L, preloadDelayMs(false,12000))
    }
    @Test fun shortTrack() = assertEquals(1024L,preloadTarget(1024,65536))
    @Test fun unknownLength() {
        assertEquals(0L,preloadOffset(-1,4000,3000))
        assertEquals(4000L,preloadTarget(-1,4000))
    }
    @Test fun skipOnlyPrefix() {
        assertEquals(0L,preloadOffset(10000,4000,-3000))
        assertEquals(3000L,preloadOffset(10000,4000,3000))
        assertEquals(4000L,preloadOffset(10000,4000,7000))
    }
    @Test fun wholeTrack() = assertEquals(10000L,preloadTarget(10000,Long.MAX_VALUE))

    @Test fun reserveUsesListeningTime() {
        assertEquals(1800L, preloadDelayMs(false, 12000, 2f))
        assertEquals(900L, preloadDelayMs(false, 24000, 2f))
        assertEquals(1800L, preloadDelayMs(false, 24000, Float.NaN))
    }
}
