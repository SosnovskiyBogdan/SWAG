package com.mochyy.mochymusic.playback

import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun flowPreservesThreeRequestsAndRepeatedIds() {
        val queue = mutableListOf("start", "flow", "flow")
        for (request in listOf("A", "B", "A")) {
            val after = manualAnchor(0, queue.size, { it + 1 }, { queue[it] != "flow" })
            queue.add(after + 1, request)
        }
        assertEquals(listOf("start", "A", "B", "A", "flow", "flow"), queue)
    }

    @Test fun shuffleUsesPlayOrderAndStopsAtFirstRecommendation() {
        val order = listOf(4, 3, 0, 2, 1)
        assertEquals(0, manualAnchor(4, order.size, { order[order.indexOf(it) + 1] }, { it != 2 }))
        assertEquals(3, manualAnchor(3, 4, { -1 }, { fail(); false }))
    }

    @Test fun reconnectNeverInterruptsCallMuteOrCast() {
        assertTrue(allowRouteResume(true, true, false, false))
        assertFalse(allowRouteResume(false, true, false, false))
        assertFalse(allowRouteResume(true, false, false, false))
        assertFalse(allowRouteResume(true, true, true, false))
        assertFalse(allowRouteResume(true, true, false, true))
    }

    @Test fun mixedOfflineAndOrdinaryFailuresShareOneTraversal() {
        val failures = FailedWindows()
        assertTrue(failures.canAdvance("online", "cached", 4))
        assertTrue(failures.canAdvance("cached", "gone", 4))
        assertFalse(failures.canAdvance("gone", "cached", 4))
    }
}
