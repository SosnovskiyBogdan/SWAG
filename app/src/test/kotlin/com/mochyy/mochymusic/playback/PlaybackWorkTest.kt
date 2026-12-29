package com.mochyy.mochymusic.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackWorkTest {
    @Test fun reorderChangesPlanEvenWithDuplicatePrevious() {
        val plan = PreloadPlan(listOf("a", "b"), "b")
        assertNotEquals(plan, PreloadPlan(listOf("b", "a"), "b"))
        assertNotEquals(plan, PreloadPlan(listOf("a"), "b"))
        assertNotEquals(PreloadPlan(emptyList(), "a"), PreloadPlan(listOf("a"), null))
        assertEquals(plan, plan.copy())
        assertTrue(PreloadPlan(emptyList(), null).empty)
    }

    @Test fun retryDoesNotSeekAnotherWindow() {
        val target = RetryWindow(1, "a")
        assertNull(target.position(target.copy(uid = 2), 50, false, 1))
        assertNull(target.position(target.copy(mediaId = "b"), 50, false, 1))
        assertNull(target.position(null, 50, false, 1))
        assertEquals(50L, target.position(target, 50, true, 1))
        assertEquals(0L, target.position(target, 50, true, 2))
        assertEquals(50L, target.position(target, 50, false, 2))
    }
}
