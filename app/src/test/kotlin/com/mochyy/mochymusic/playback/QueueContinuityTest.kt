package com.mochyy.mochymusic.playback

import org.junit.Assert.*
import org.junit.Test

class QueueContinuityTest {
    @Test fun noRetryLoopOnOneOrTwoItems() {
        val failures = FailedWindows()
        assertFalse(failures.canAdvance(0, 0, 1))
        failures.reset()
        assertTrue(failures.canAdvance(0, 1, 2))
        assertFalse(failures.canAdvance(1, 0, 2))
    }

    @Test fun limitIsOneTraversalEvenWhenShuffled() {
        val failures = FailedWindows()
        val order = listOf(4, 2, 1, 3, 0)
        order.zipWithNext().forEach { (from, to) ->
            assertTrue(failures.canAdvance(from, to, order.size))
        }
        assertFalse(failures.canAdvance(0, 4, order.size))
        failures.reset()
        assertTrue(failures.canAdvance(0, 4, order.size))
        assertFalse(failures.canAdvance(4, null, order.size))
    }

    @Test fun albumIdentityBeatsTitle() {
        assertTrue(sameAlbum("A", "A", "Album", "Альбом", null, null))
        assertFalse(sameAlbum("A", "B", "Best", "Best", null, null))
        assertFalse(sameAlbum(null, null, "Hits", "Hits", "A", "B"))
        assertTrue(sameAlbum(null, null, " Hits ", "hits", "Band", "band"))
        assertFalse(sameAlbum("", "", "", "", null, null))
    }

    @Test fun restoreOnlyTheUnchangedShuffle() {
        val original = listOf(2, 1, 0)
        assertTrue(canRestoreShuffle(original, listOf(1, 0), listOf(1, 0)))
        assertFalse(canRestoreShuffle(original, listOf(1, 0), listOf(0, 1)))
        assertFalse(canRestoreShuffle(null, listOf(0), listOf(0)))
    }

    @Test fun offlineHasPriorityOverRoamingPreferences() {
        assertTrue(pauseForDataPolicy(true, false, false))
        assertTrue(pauseForDataPolicy(false, true, true))
        assertFalse(pauseForDataPolicy(false, false, true))
        assertFalse(pauseForDataPolicy(false, true, false))
    }

    @Test fun automaticJobsWaitForManualJobs() {
        assertTrue(admitAutoDownload(2, false, 3))
        assertFalse(admitAutoDownload(3, false, 3))
        assertFalse(admitAutoDownload(1, true, 3))
    }
}
