package com.mochyy.mochymusic.ui.player

import org.junit.Assert.*
import org.junit.Test

class DiscMotionTest {
    @Test fun noSquareAtCentre() {
        assertEquals(0f, recordOpacity(0f,0f),0f)
        assertEquals(0.5f, recordOpacity(0.12f,0f),0.001f)
        for (p in 24..110) assertEquals(1f, recordOpacity(p / 100f,0f),0f)
    }
    @Test fun reversible() {
        val weights = (-10..110).map { recordOpacity(it / 100f, 0f) }
        assertTrue(weights.zipWithNext().all { (a,b) -> b >= a && b - a < 0.065f })
    }
    @Test fun lyricsRestoresThumbnail() {
        assertEquals(0f,recordOpacity(1f,1f),0f)
        assertEquals(0.5f,recordOpacity(1f,0.3f),0.001f)
    }
    @Test fun spinDoesNotJump() {
        assertEquals(1f/30f,spinStepSeconds(800000000L),0.00001f)
        assertEquals(0f,spinStepSeconds(-10),0f)
    }
    @Test fun simulatedCadence() {
        for (hz in listOf(30,60,90,120,144)) {
            val sample = MotionSample()
            for (n in 0..hz) sample.frame(n*1000000000L/hz)
            assertEquals(hz, sample.fps)
            assertEquals(0,sample.slow)
        }
    }
    @Test fun countsLongIntervals() {
        val sample = MotionSample()
        listOf(0L,10L,60L,70L).forEach { sample.frame(it*1000000) }
        assertEquals(1,sample.slow)
        assertEquals(43,sample.fps)
    }
}
