package com.mochyy.mochymusic.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueShuffleTest {
    @Test fun everyWindowAppearsOnceIncludingPastManualEntries() {
        for (size in 1..24) for (current in 0 until size) for (history in listOf(false, true)) {
            val order = queueShuffleOrder(size, current, size / 2, history) { QueueKind.values()[it % 3] }
            assertEquals((0 until size).toList(), order.sorted())
            assertEquals(current, order[if (history) current else 0])
            if (history) assertEquals((0 until current).toList(), order.take(current))
        }
    }

    @Test fun manualBeforePlaylistBeforeAddedBeforeAutoplay() {
        val order = queueShuffleOrder(10, 2, 5, true) {
            when (it) {
                4, 7 -> QueueKind.MANUAL
                5, 9 -> QueueKind.AUTOPLAY
                else -> QueueKind.REGULAR
            }
        }
        assertEquals(listOf(0, 1, 2, 4, 7, 3), order.take(6))
        assertEquals(setOf(6, 8), order.drop(6).take(2).toSet())
        assertEquals(listOf(5, 9), order.takeLast(2))
    }
}
