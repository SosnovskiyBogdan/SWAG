package com.mochyy.mochymusic

import org.junit.Assert.*
import org.junit.Test

class SwagPreferencesTest {
    @Test fun coverNeverUnlikes() {
        assertTrue(requestedLike(false, true))
        assertTrue(requestedLike(true, true))
        assertFalse(requestedLike(true, false))
    }
    @Test fun toggleUsesStoredValue() {
        assertTrue(requestedLike(false, null))
        assertFalse(requestedLike(true, null))
    }
    @Test fun manualSetupStillAvailable() {
        assertTrue(showFlowInvite(true, false))
        assertFalse(showFlowInvite(true, true))
        assertTrue(showFlowInvite(false, true))
    }
    @Test fun customArtistFirst() {
        assertEquals(listOf("Экси", "КРИСПИ"), flowSeeds(listOf(" Экси ", ""), listOf("экси", "КРИСПИ")))
        assertTrue(flowSeeds(emptyList(), emptyList()).isEmpty())
    }
}
