package com.mochyy.mochymusic.ui.player.studio

import org.junit.Assert.assertEquals
import org.junit.Test

class FinishSelectionTest {
    @Test fun eachStyleRemembersItsOwnFinish() {
        var saved = ""
        repeat(9) { saved = changeFinish(saved, "style$it", it % FinishCount) }
        repeat(9) { assertEquals(it % FinishCount, selectedFinish(saved, "style$it")) }
    }
    @Test fun resettingDoesNotAffectOtherStyles() {
        var saved = changeFinish("", "BEDSIDE_TILES", 3)
        saved = changeFinish(saved, "BEDSIDE", 4)
        saved = changeFinish(saved, "BEDSIDE", 0)
        assertEquals(0, selectedFinish(saved, "BEDSIDE"))
        assertEquals(3, selectedFinish(saved, "BEDSIDE_TILES"))
    }
    @Test fun invalidOrMissingValuesUseOriginal() {
        for (bad in listOf("", "a=-1", "a=5", "a=xyz", "aa=1")) assertEquals(0, selectedFinish(bad, "a"))
    }
    @Test fun repeatedEditsDoNotAccumulate() {
        var saved = ""
        repeat(100) { saved = changeFinish(saved, "TURNTABLE", 1 + it % 4) }
        assertEquals("TURNTABLE=4", saved)
    }
}
