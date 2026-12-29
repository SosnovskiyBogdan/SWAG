package com.mochyy.mochymusic.lyrics

import org.junit.Assert.*
import org.junit.Test

class LyricNavigationTest {
    @Test fun timingHonoursCorrectionAndNeverSeeksPlainText() {
        assertNull(lyricSeekPosition(2000L, 300, false))
        assertEquals(1700L, lyricSeekPosition(2000L, 300, true))
        assertEquals(2300L, lyricSeekPosition(2000L, -300, true))
        assertEquals(0L, lyricSeekPosition(2000L, 5000, true))
    }

    @Test fun matchesEveryOccurrenceAndPreservesOriginalIndices() {
        assertEquals(listOf(LyricHit(0, 0, 3), LyricHit(0, 4, 7), LyricHit(2, 1, 4)),
            lyricHits(listOf("ЁЖИ ежи", "", " Ежи"), " ежи "))
        assertTrue(lyricHits(listOf("line"), "  ").isEmpty())
        assertEquals(listOf(LyricHit(0, 2, 3)), lyricHits(listOf("ab*"), "*"))
    }

    @Test fun cyclesInBothDirectionsAndHandlesNoMatches() {
        assertEquals(0, nextLyricHit(2, 1, 3))
        assertEquals(2, nextLyricHit(0, -1, 3))
        assertEquals(0, nextLyricHit(0, -1, 0))
    }

    @Test fun voicesStayDistinctWithoutColour() {
        assertEquals("Голос 1", lyricPart(null, false))
        assertEquals("Голос 2", lyricPart("v2", false))
        assertEquals("Вместе", lyricPart("v1000", false))
        assertEquals("Бэк-вокал", lyricPart("v2", true))
        assertEquals("Анна", lyricPart("Анна", false))
    }

    @Test fun timingBounds() {
        assertNull(lyricSeekPosition(-1, -500, true))
        assertEquals(3000L, lyricSeekPosition(2900, -500, true, 3000))
        assertEquals(3400L, lyricSeekPosition(2900, -500, true, -1))
        assertEquals(listOf(-5000, -200, 0, 100, 5000), listOf(-9000, -160, 4, 144, 7500).map(::manualOffset))
    }

    @Test fun originalRangesAndNames() {
        assertEquals(listOf(LyricHit(0, 1, 8)), lyricHits(listOf(" ёж   да!"), "Еж да"))
        assertEquals("Бэк-вокал · Анна", lyricPart(" Анна ", true))
        assertEquals("Вместе", lyricPart(" V1000 ", false))
    }
}
